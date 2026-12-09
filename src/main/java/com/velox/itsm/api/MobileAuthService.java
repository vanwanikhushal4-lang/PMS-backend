package com.velox.itsm.api;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import javax.mail.Authenticator;
import javax.mail.BodyPart;
import javax.mail.Message;
import javax.mail.Multipart;
import javax.mail.PasswordAuthentication;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;

import org.hibernate.Query;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.velox.itsm.dao.mail;
import com.velox.itsm.model.company_code_master;
import com.velox.itsm.model.loginmaster;
import com.velox.itsm.model.mail_config;

/**
 * Handles password change and forgot-password OTP reset flows against scm7 loginmaster.
 */
@Service
@Transactional
public class MobileAuthService {

	private static final DateTimeFormatter OTP_TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static final long OTP_TTL_SECONDS = 300L;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final SessionFactory sessionFactory;

	public MobileAuthService(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}

	public Map<String, Object> changePassword(MobileChangePasswordRequest req, MobileUserClaims user) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Payload is required");
		}
		String oldPass = req.getOldPassword() == null ? "" : req.getOldPassword();
		String newPass = req.getNewPassword() == null ? "" : req.getNewPassword();
		String confirmPass = req.getConfirmPassword() == null ? "" : req.getConfirmPassword();

		if (oldPass.isEmpty() || newPass.isEmpty() || confirmPass.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"oldPassword, newPassword, and confirmPassword are required");
		}
		if (!newPass.equals(confirmPass)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "password_mismatch",
					"newPassword and confirmPassword do not match");
		}
		if (newPass.equals(oldPass)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "same_password",
					"New password must differ from current password");
		}
		if (newPass.length() < 6) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "weak_password",
					"New password must be at least 6 characters");
		}

		loginmaster account = findLoginAccount(user.getUsername(), user.getCompany());
		if (!"Non-AD".equalsIgnoreCase(trimOrEmpty(account.getLOGIN_TYPE()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ad_managed_account",
					"Active Directory accounts must change passwords via your directory provider");
		}
		if (!oldPass.equals(account.getPASSWORD())) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "invalid_password",
					"Current password is incorrect");
		}

		updatePasswords(account, newPass);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("status", "success");
		response.put("message", "Password updated successfully");
		return response;
	}

	public Map<String, Object> requestForgotPasswordOtp(MobileForgotPasswordRequest req) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Payload is required");
		}
		String companyCode = trimOrEmpty(req.getCompanyCode());
		String username = trimOrEmpty(req.getUsername());
		if (companyCode.isEmpty() || username.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"companyCode and username are required");
		}

		String companyName = resolveCompanyName(companyCode);
		loginmaster account = findLoginAccount(username, companyName);
		if (!"Non-AD".equalsIgnoreCase(trimOrEmpty(account.getLOGIN_TYPE()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ad_managed_account",
					"Active Directory accounts cannot reset password here");
		}
		String email = trimOrEmpty(account.getEMAIL());
		if (email.isEmpty() || "NA".equalsIgnoreCase(email)) {
			throw new MobileApiException(HttpStatus.CONFLICT, "email_missing",
					"No registered email found for this account");
		}

		String otp = String.format("%06d", RANDOM.nextInt(1_000_000));
		account.setMailOTP(otp);
		account.setTIMESTAMP(LocalDateTime.now().format(OTP_TS_FORMAT));
		currentSession().update(account);

		boolean emailSent = trySendResetMail(account.getFULL_NAME(), account.getCOMPANY(), otp, email);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("status", "otp_generated");
		response.put("maskedEmail", maskEmail(email));
		response.put("emailSent", emailSent);
		response.put("expiresInSeconds", OTP_TTL_SECONDS);
		return response;
	}

	public Map<String, Object> resetPasswordWithOtp(MobileResetPasswordRequest req) {
		if (req == null) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request", "Payload is required");
		}
		String companyCode = trimOrEmpty(req.getCompanyCode());
		String username = trimOrEmpty(req.getUsername());
		String otp = trimOrEmpty(req.getOtp());
		String newPass = req.getNewPassword() == null ? "" : req.getNewPassword();
		String confirmPass = req.getConfirmPassword() == null ? "" : req.getConfirmPassword();

		if (companyCode.isEmpty() || username.isEmpty() || otp.isEmpty()
				|| newPass.isEmpty() || confirmPass.isEmpty()) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "invalid_request",
					"companyCode, username, otp, newPassword, and confirmPassword are required");
		}
		if (!newPass.equals(confirmPass)) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "password_mismatch",
					"newPassword and confirmPassword do not match");
		}
		if (newPass.length() < 6) {
			throw new MobileApiException(HttpStatus.BAD_REQUEST, "weak_password",
					"New password must be at least 6 characters");
		}

		String companyName = resolveCompanyName(companyCode);
		loginmaster account = findLoginAccount(username, companyName);
		if (!"Non-AD".equalsIgnoreCase(trimOrEmpty(account.getLOGIN_TYPE()))) {
			throw new MobileApiException(HttpStatus.CONFLICT, "ad_managed_account",
					"Active Directory accounts cannot reset password here");
		}

		String storedOtp = trimOrEmpty(account.getMailOTP());
		String ts = trimOrEmpty(account.getTIMESTAMP());
		if (storedOtp.isEmpty() || !storedOtp.equals(otp)) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "invalid_otp", "Invalid verification code");
		}
		if (isOtpExpired(ts)) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "otp_expired",
					"Verification code has expired");
		}

		account.setMailOTP(null);
		updatePasswords(account, newPass);

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("status", "success");
		response.put("message", "Password reset successfully");
		return response;
	}

	@SuppressWarnings("unchecked")
	private String resolveCompanyName(String companyCode) {
		Query query = currentSession().createQuery(
				"FROM company_code_master WHERE COMPANY_CODE = :code");
		query.setParameter("code", companyCode);
		query.setMaxResults(1);
		List<company_code_master> rows = query.list();
		if (rows.isEmpty() || trimOrEmpty(rows.get(0).getCOMPANY_NAME()).isEmpty()) {
			throw new MobileApiException(HttpStatus.UNAUTHORIZED, "invalid_company", "Invalid company code");
		}
		return rows.get(0).getCOMPANY_NAME().trim();
	}

	@SuppressWarnings("unchecked")
	private loginmaster findLoginAccount(String username, String companyName) {
		Query query = currentSession().createQuery(
				"FROM loginmaster WHERE USERNAME = :username AND COMPANY = :company");
		query.setParameter("username", trimOrEmpty(username));
		query.setParameter("company", trimOrEmpty(companyName));
		query.setMaxResults(1);
		List<loginmaster> rows = query.list();
		if (rows.isEmpty()) {
			throw new MobileApiException(HttpStatus.NOT_FOUND, "user_not_found", "User account not found");
		}
		return rows.get(0);
	}

	private void updatePasswords(loginmaster account, String newPassword) {
		account.setPASSWORD(newPassword);
		currentSession().update(account);

		Query userUpdate = currentSession().createQuery(
				"UPDATE usermaster SET PASSWORD = :pwd, CONFPASS = :pwd "
						+ "WHERE USERNAME = :username AND COMPANY = :company");
		userUpdate.setParameter("pwd", newPassword);
		userUpdate.setParameter("username", account.getUSERNAME());
		userUpdate.setParameter("company", account.getCOMPANY());
		userUpdate.executeUpdate();

		Query enggUpdate = currentSession().createQuery(
				"UPDATE enggmaster SET ENG_PWD = :pwd, CONFPASS = :pwd "
						+ "WHERE ENG_UNAME = :username AND E_COMPANY = :company");
		enggUpdate.setParameter("pwd", newPassword);
		enggUpdate.setParameter("username", account.getUSERNAME());
		enggUpdate.setParameter("company", account.getCOMPANY());
		enggUpdate.executeUpdate();
	}

	private boolean trySendResetMail(String fullname, String company, String otp, String email) {
		mail_config dbConfig = findMailConfig(company);
		if (dbConfig != null && sendViaMailConfig(dbConfig, fullname, otp, email)) {
			return true;
		}
		String smtpUser = System.getenv("SCM_SMTP_USER");
		String smtpPass = System.getenv("SCM_SMTP_PASSWORD");
		if (smtpUser == null || smtpUser.trim().isEmpty()
				|| smtpPass == null || smtpPass.trim().isEmpty()) {
			return false;
		}
		try {
			String res = new mail().SendMailToMailID(
					fullname == null || fullname.trim().isEmpty() ? "User" : fullname.trim(),
					otp,
					email);
			return "Success".equalsIgnoreCase(res);
		} catch (Exception ex) {
			return false;
		}
	}

	@SuppressWarnings("unchecked")
	private mail_config findMailConfig(String company) {
		try {
			if (!trimOrEmpty(company).isEmpty()) {
				Query q = currentSession().createQuery(
						"FROM mail_config WHERE COMPANY = :company ORDER BY SNO DESC");
				q.setParameter("company", trimOrEmpty(company));
				q.setMaxResults(1);
				List<mail_config> rows = q.list();
				if (!rows.isEmpty()) {
					return rows.get(0);
				}
			}
			Query fallback = currentSession().createQuery("FROM mail_config ORDER BY SNO DESC");
			fallback.setMaxResults(1);
			List<mail_config> all = fallback.list();
			return all.isEmpty() ? null : all.get(0);
		} catch (Exception ex) {
			return null;
		}
	}

	private static boolean sendViaMailConfig(mail_config cfg, String fullname, String otp, String recipientEmail) {
		String host = trimOrEmpty(cfg.getHOST());
		String username = trimOrEmpty(cfg.getE_MAIL());
		String password = cfg.getPASSWRD() == null ? "" : cfg.getPASSWRD();
		String fromAddress = trimOrEmpty(cfg.getSENDERID()).isEmpty() ? username : trimOrEmpty(cfg.getSENDERID());
		if (host.isEmpty() || "NA".equalsIgnoreCase(host)
				|| username.isEmpty() || "NA".equalsIgnoreCase(username)
				|| password.trim().isEmpty()) {
			return false;
		}
		int port = cfg.getPORT() > 0 ? cfg.getPORT() : 587;
		boolean authEnabled = !"false".equalsIgnoreCase(trimOrEmpty(cfg.getAUTHO()));
		boolean startTls = !"false".equalsIgnoreCase(trimOrEmpty(cfg.getSTART_TLS()));

		Properties props = new Properties();
		props.put("mail.smtp.host", host);
		props.put("mail.smtp.port", String.valueOf(port));
		props.put("mail.smtp.auth", String.valueOf(authEnabled));
		props.put("mail.smtp.starttls.enable", String.valueOf(startTls));
		props.put("mail.smtp.ssl.protocols", "TLSv1.2");
		props.put("mail.smtp.ssl.trust", host);
		if (port == 465) {
			props.put("mail.smtp.ssl.enable", "true");
		}

		try {
			javax.mail.Session mailSession = authEnabled
					? javax.mail.Session.getInstance(props, new Authenticator() {
						@Override
						protected PasswordAuthentication getPasswordAuthentication() {
							return new PasswordAuthentication(username, password);
						}
					})
					: javax.mail.Session.getInstance(props);

			String displayName = (fullname == null || fullname.trim().isEmpty()) ? "User" : fullname.trim();
			String bodyHtml = "<b>This is an electronically auto-generated email. Please do not reply to this message.</b><br><br>"
					+ "Dear " + displayName + ",<br><br>"
					+ "We have received a request to reset your password. Please use the following OTP (One-Time Password) to complete the process:<br><br>"
					+ "<b style='font-size: 24px; color: #007bff;'>" + otp + "</b><br><br>"
					+ "This OTP is valid for the next 5 minutes. If you did not request this, please ignore this email.<br><br>"
					+ "<p>Best Regards,<br>Velox Solutions Pvt. Ltd.</p>";

			MimeMessage message = new MimeMessage(mailSession);
			message.setFrom(new InternetAddress(fromAddress));
			message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipientEmail));
			message.setSubject("One-Time Password");

			BodyPart messageBodyPart = new MimeBodyPart();
			messageBodyPart.setContent(bodyHtml, "text/html");
			Multipart multipart = new MimeMultipart();
			multipart.addBodyPart(messageBodyPart);
			message.setContent(multipart);

			Transport.send(message);
			return true;
		} catch (Exception ex) {
			return false;
		}
	}

	private static boolean isOtpExpired(String timestampStr) {
		if (timestampStr.isEmpty()) {
			return true;
		}
		try {
			LocalDateTime issued = LocalDateTime.parse(timestampStr, OTP_TS_FORMAT);
			long seconds = Duration.between(issued, LocalDateTime.now()).getSeconds();
			return seconds < 0 || seconds > OTP_TTL_SECONDS;
		} catch (Exception ex) {
			return true;
		}
	}

	private static String maskEmail(String email) {
		int at = email.indexOf('@');
		if (at <= 0) {
			return email;
		}
		String local = email.substring(0, at);
		String domain = email.substring(at);
		String prefix = local.length() > 2 ? local.substring(0, 3) : local.substring(0, 1);
		return prefix + "****" + domain;
	}

	private Session currentSession() {
		return sessionFactory.getCurrentSession();
	}

	private static String trimOrEmpty(String value) {
		return value == null ? "" : value.trim();
	}
}
