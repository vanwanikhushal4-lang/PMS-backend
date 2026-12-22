package com.velox.itsm.api;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
class MobileExpoPushClient {
	private static final String API = "https://exp.host/--/api/v2/push/";
	private static final Pattern TOKEN = Pattern.compile("(ExponentPushToken|ExpoPushToken)\\[[A-Za-z0-9_-]{1,200}\\]");
	private static final Pattern RECEIPT = Pattern.compile("[A-Za-z0-9_-]{1,128}");
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
	private final ObjectMapper json;
	private final String accessToken;

	MobileExpoPushClient(ObjectMapper json, @Value("${pms.notifications.push.expo-access-token:}") String accessToken) {
		this.json = json;
		this.accessToken = accessToken.trim();
	}

	static boolean isExpoToken(String token) {
		return token != null && TOKEN.matcher(token).matches();
	}

	Result send(String token, String eventKey) {
		return post("send", Map.of(
				"to", token,
				"title", "Task overdue",
				"body", "Open PMS to view your task alerts.",
				"data", Map.of("type", "pms-task-alert"),
				"channelId", "task-alerts",
				"sound", "default",
				"priority", "high",
				"ttl", 3600,
				"collapseId", eventKey,
				"tag", eventKey), null);
	}

	Result receipt(String id) {
		return post("getReceipts", Map.of("ids", List.of(id)), id);
	}

	private Result post(String path, Map<String, ?> payload, String receiptId) {
		try {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(API + path))
					.timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
					.header("Accept", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));
			if (!accessToken.isEmpty()) request.header("Authorization", "Bearer " + accessToken);
			HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
			int status = response.statusCode();
			if (status == 429 || status >= 500) return Result.retry("EXPO_HTTP_" + status);
			if (status < 200 || status >= 300) return Result.failed("EXPO_HTTP_" + status);
			JsonNode body = json.readTree(response.body());
			JsonNode data = body.path("data");
			if (receiptId != null) data = data.path(receiptId);
			if ("ok".equals(data.path("status").asText())) {
				if (receiptId != null) return new Result(Outcome.ACCEPTED, null, null);
				String id = data.path("id").asText();
				return RECEIPT.matcher(id).matches()
						? new Result(Outcome.TICKETED, id, null) : Result.retry("EXPO_MISSING_TICKET");
			}
			if ("error".equals(data.path("status").asText())) {
				switch (data.path("details").path("error").asText()) {
					case "DeviceNotRegistered":
						return new Result(Outcome.INACTIVE_DEVICE, null, "EXPO_DEVICE_NOT_REGISTERED");
					case "MessageRateExceeded":
						return Result.retry("EXPO_MESSAGE_RATE");
					case "InvalidCredentials":
					case "MismatchSenderId":
						return Result.failed("EXPO_CREDENTIALS");
					default:
						return Result.failed("EXPO_NOTIFICATION_REJECTED");
				}
			}
			if (body.path("errors").isArray() && !body.path("errors").isEmpty()) {
				return Result.failed("EXPO_REQUEST_REJECTED");
			}
			return Result.retry(receiptId == null ? "EXPO_INVALID_RESPONSE" : "EXPO_RECEIPT_PENDING");
		} catch (InterruptedException error) {
			Thread.currentThread().interrupt();
			return Result.retry("EXPO_INTERRUPTED");
		} catch (IOException error) {
			return Result.retry("EXPO_CONNECTION_ERROR");
		}
	}

	enum Outcome { TICKETED, ACCEPTED, INACTIVE_DEVICE, RETRY, FAILED }

	static final class Result {
		final Outcome outcome;
		final String receiptId;
		final String error;

		Result(Outcome outcome, String receiptId, String error) {
			this.outcome = outcome;
			this.receiptId = receiptId;
			this.error = error;
		}

		static Result retry(String code) { return new Result(Outcome.RETRY, null, code); }
		static Result failed(String code) { return new Result(Outcome.FAILED, null, code); }
	}
}
