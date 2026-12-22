package com.velox.itsm.api;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.hibernate.LockMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.velox.itsm.model.MobileDeviceToken;
import com.velox.itsm.model.TaskOverdueDelivery;

@Component
class MobileOverduePushWorker {
	private static final Logger LOG = LoggerFactory.getLogger(MobileOverduePushWorker.class);
	private static final Set<String> PENDING = Set.of("QUEUED", "RETRY", "TICKETED");
	private final SessionFactory sessions;
	private final TransactionTemplate transaction;
	private final MobileOverdueNotificationService overdue;
	private final MobileExpoPushClient expo;
	private final boolean enabled;

	MobileOverduePushWorker(SessionFactory sessions, PlatformTransactionManager manager,
			MobileOverdueNotificationService overdue, MobileExpoPushClient expo,
			@Value("${pms.notifications.push.enabled:false}") boolean enabled) {
		this.sessions = sessions;
		this.transaction = new TransactionTemplate(manager);
		this.overdue = overdue;
		this.expo = expo;
		this.enabled = enabled;
	}

	@Scheduled(fixedDelayString = "${pms.notifications.push.scan-ms:60000}")
	public void scan() {
		scanAt(LocalDateTime.now(ZoneOffset.UTC));
	}

	void scanAt(LocalDateTime now) {
		if (!enabled) return;
		List<Long> ids = transaction.execute(status -> sessions.getCurrentSession().createQuery(
				"SELECT srNo FROM TaskOverdueDelivery WHERE channel = 'PUSH' "
				+ "AND deliveryStatus IN (:pending) AND retryAt <= :now ORDER BY retryAt, srNo", Long.class)
				.setParameterList("pending", PENDING).setParameter("now", now).setMaxResults(50).list());
		long started = System.nanoTime();
		for (Long id : ids) {
			try {
				transaction.executeWithoutResult(status -> process(id, now));
			} catch (RuntimeException failure) {
				LOG.warn("PMS push processing failed for row {} ({})", id, failure.getClass().getSimpleName());
			}
			// The scheduled executor also runs other PMS jobs.
			if (Thread.currentThread().isInterrupted() || System.nanoTime() - started > 8_000_000_000L) break;
		}
	}

	private void process(long id, LocalDateTime now) {
		Session session = sessions.getCurrentSession();
		TaskOverdueDelivery delivery = session.get(TaskOverdueDelivery.class, id, LockMode.PESSIMISTIC_WRITE);
		if (delivery == null || !"PUSH".equals(delivery.getChannel()) || !PENDING.contains(delivery.getDeliveryStatus())
				|| delivery.getRetryAt() == null || delivery.getRetryAt().isAfter(now)) return;
		LocalDateTime expiresAt = delivery.getCreatedAt().plusHours(24);
		if (!now.isBefore(expiresAt)) {
			update(delivery, "FAILED", "EXPO_DELIVERY_EXPIRED", now, null);
			return;
		}
		MobileDeviceToken device = activeDevice(session, delivery);
		boolean ticketed = delivery.getPushReceiptId() != null;
		if (device == null || (!ticketed && !overdue.isCurrentPushRecipient(delivery, now))) {
			update(delivery, "CANCELLED", "RECIPIENT_OR_TASK_CHANGED", now, null);
			return;
		}
		MobileExpoPushClient.Result result;
		if (ticketed) {
			result = expo.receipt(delivery.getPushReceiptId());
		} else {
			delivery.setAttempts(delivery.getAttempts() + 1);
			delivery.setLastAttemptAt(now);
			result = expo.send(device.getDeviceToken(), delivery.getEventKey());
		}
		switch (result.outcome) {
			case TICKETED:
				delivery.setPushReceiptId(result.receiptId);
				update(delivery, "TICKETED", null, now, now.plusMinutes(15));
				break;
			case ACCEPTED:
				delivery.setDeliveredAt(now);
				update(delivery, "ACCEPTED", null, now, null);
				break;
			case INACTIVE_DEVICE:
				if (!device.getUpdatedAt().isAfter(delivery.getLastAttemptAt())) {
					device.setActiveStatus("False");
					device.setUpdatedAt(now);
				}
				update(delivery, "FAILED", result.error, now, null);
				break;
			case RETRY:
				if (ticketed) {
					update(delivery, "TICKETED", result.error, now, now.plusMinutes(15));
				} else if (delivery.getAttempts() < 5) {
					update(delivery, "RETRY", result.error, now, now.plusMinutes(1L << (delivery.getAttempts() - 1)));
				} else {
					update(delivery, "FAILED", result.error, now, null);
				}
				break;
			case FAILED:
				update(delivery, "FAILED", result.error, now, null);
				break;
		}
	}

	private MobileDeviceToken activeDevice(Session session, TaskOverdueDelivery delivery) {
		String prefix = delivery.getRecipientLoginId() + ":";
		if (!delivery.getRecipientKey().startsWith(prefix)) return null;
		MobileDeviceToken device = session.createQuery(
				"FROM MobileDeviceToken device WHERE device.tokenHash = :hash AND device.loginId = :loginId "
				+ "AND device.company = :company AND device.activeStatus = 'True' "
				+ "AND device.platform IN ('IOS', 'ANDROID')", MobileDeviceToken.class)
				.setParameter("hash", delivery.getRecipientKey().substring(prefix.length()))
				.setParameter("loginId", delivery.getRecipientLoginId()).setParameter("company", delivery.getCompany())
				.setLockMode("device", LockMode.PESSIMISTIC_WRITE).uniqueResult();
		return device != null && MobileExpoPushClient.isExpoToken(device.getDeviceToken()) ? device : null;
	}

	private void update(TaskOverdueDelivery delivery, String state, String error,
			LocalDateTime now, LocalDateTime retryAt) {
		delivery.setDeliveryStatus(state);
		delivery.setLastError(error);
		delivery.setUpdatedAt(now);
		delivery.setRetryAt(retryAt);
	}
}
