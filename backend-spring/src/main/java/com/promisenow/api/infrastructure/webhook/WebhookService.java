package com.promisenow.api.infrastructure.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 서버 오류를 Slack 형식의 Incoming Webhook으로 알린다. Mattermost도 같은 형식을 받는다.
 *
 * <p>주소(WEBHOOK_SLACK_URL)가 비어 있으면 아무것도 보내지 않는다. 전송은 비동기라 API 응답을 늦추지 않고,
 * 실패해도 로그만 남긴다. 웹훅 주소는 그 자체가 비밀값이므로 로그에 남기지 않는다.
 */
@Slf4j
@Service
public class WebhookService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
    private static final int MAX_FIELD_LENGTH = 1_500;

    private final String webhookUrl;
    private final ObjectMapper objectMapper;
    /** 웹훅을 쓰지 않는 환경에서는 만들지 않도록 첫 전송 때 만든다. */
    private HttpClient httpClient;

    public WebhookService(@Value("${WEBHOOK_SLACK_URL:}") String webhookUrl, ObjectMapper objectMapper) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.objectMapper = objectMapper;
    }

    /** 핸들러가 의도대로 처리한 예외 */
    public void sendHandledExceptionNotification(
            String exceptionType, String errorMessage, String endpoint, String userInfo) {
        send("처리된 예외: " + clean(exceptionType)
                + "\n요청: " + clean(endpoint)
                + "\n요청자: " + clean(userInfo)
                + "\n" + codeBlock(errorMessage));
    }

    /** 처리하지 못한 예외 */
    public void sendUnhandledExceptionNotification(String exceptionType, String errorMessage, String stackTrace) {
        send("처리되지 않은 예외: " + clean(exceptionType)
                + "\n" + codeBlock(errorMessage)
                + "\n" + codeBlock(stackTrace));
    }

    /** DB 제약조건 위반 */
    public void sendDatabaseConstraintError(String errorMessage, String sqlStatement, String constraintInfo) {
        send("DB 제약조건 위반: " + clean(constraintInfo)
                + "\nSQL: " + clean(sqlStatement)
                + "\n" + codeBlock(errorMessage));
    }

    private void send(String text) {
        if (webhookUrl.isEmpty()) {
            return;
        }
        try {
            post(objectMapper.writeValueAsString(Map.of("text", text)));
        } catch (JsonProcessingException | RuntimeException e) {
            // 알림 실패가 API 응답에 영향을 주면 안 된다. 메시지에 주소가 들어 있을 수 있어 종류만 남긴다.
            log.error("웹훅 요청을 보내지 못했습니다: {}", e.getClass().getSimpleName());
        }
    }

    /** 테스트에서 실제 전송을 막기 위해 분리했다. */
    void post(String body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(webhookUrl))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        client().sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .whenComplete((response, error) -> {
                    if (error != null) {
                        log.warn("웹훅 전송 실패: {}", error.getClass().getSimpleName());
                    } else if (response.statusCode() >= 300) {
                        log.warn("웹훅 전송 실패: HTTP {}", response.statusCode());
                    }
                });
    }

    private synchronized HttpClient client() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        }
        return httpClient;
    }

    private static String codeBlock(String value) {
        return "```\n" + clean(value) + "\n```";
    }

    /** 예외 메시지에는 사용자가 보낸 값이 섞이므로 길이를 줄이고 멘션과 코드 블록 문법을 무력화한다. */
    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return "(없음)";
        }
        String cut = value.length() > MAX_FIELD_LENGTH ? value.substring(0, MAX_FIELD_LENGTH) + "\n(생략)" : value;
        return cut.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("`", "'")
                .replace("@", "@\u200B");
    }
}
