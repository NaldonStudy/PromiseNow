package com.promisenow.api.infrastructure.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 실제 웹훅 주소로는 보내지 않는다. 전송 직전의 본문을 가로채 확인한다. */
class WebhookServiceTest {

    private static final String URL = "https://webhook.invalid/hook";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static class RecordingWebhookService extends WebhookService {
        final List<String> bodies = new ArrayList<>();

        RecordingWebhookService(String url) {
            super(url, new ObjectMapper());
        }

        @Override
        void post(String body) {
            bodies.add(body);
        }
    }

    private String sentText(RecordingWebhookService service) throws Exception {
        assertThat(service.bodies).hasSize(1);
        return objectMapper.readTree(service.bodies.get(0)).get("text").asText();
    }

    @Test
    @DisplayName("주소가 없으면 아무것도 보내지 않는다")
    void doesNotSendWithoutUrl() {
        for (String url : new String[] {null, "", "  "}) {
            RecordingWebhookService service = new RecordingWebhookService(url);
            service.sendHandledExceptionNotification("AppException", "메시지", "GET /api/rooms", "웹 브라우저");
            service.sendUnhandledExceptionNotification("NullPointerException", "메시지", "stack");
            service.sendDatabaseConstraintError("메시지", "insert", "uk_room");
            assertThat(service.bodies).isEmpty();
        }
    }

    @Test
    @DisplayName("처리한 예외는 종류, 메시지, 엔드포인트, 요청자를 담는다")
    void handledException() throws Exception {
        RecordingWebhookService service = new RecordingWebhookService(URL);
        service.sendHandledExceptionNotification("AppException", "방을 찾을 수 없습니다", "GET /api/rooms/1", "Postman");
        assertThat(sentText(service)).contains("AppException", "방을 찾을 수 없습니다", "GET /api/rooms/1", "Postman");
    }

    @Test
    @DisplayName("처리하지 못한 예외는 스택 트레이스를 담고 길면 자른다")
    void unhandledExceptionTruncatesStackTrace() throws Exception {
        RecordingWebhookService service = new RecordingWebhookService(URL);
        service.sendUnhandledExceptionNotification("IllegalStateException", "실패", "at com.promisenow.Foo\n" + "x".repeat(10_000));
        String text = sentText(service);
        assertThat(text).contains("IllegalStateException", "실패", "at com.promisenow.Foo", "(생략)");
        assertThat(text.length()).isLessThan(4_000);
    }

    @Test
    @DisplayName("DB 제약조건 위반은 SQL과 제약조건을 담는다")
    void databaseConstraintError() throws Exception {
        RecordingWebhookService service = new RecordingWebhookService(URL);
        service.sendDatabaseConstraintError("Duplicate entry", "insert into room", "uk_invite_code");
        assertThat(sentText(service)).contains("Duplicate entry", "insert into room", "uk_invite_code");
    }

    @Test
    @DisplayName("사용자가 넣은 값으로 전체 알림이나 코드 블록 탈출을 만들 수 없다")
    void escapesUserInput() throws Exception {
        RecordingWebhookService service = new RecordingWebhookService(URL);
        service.sendHandledExceptionNotification("AppException", "<!channel> ``` @all & @here", "GET /", "Postman");
        String text = sentText(service);
        assertThat(text).doesNotContain("<!channel>", "@all", "@here").contains("&lt;!channel&gt;", "&amp;");
        assertThat(text.split("```", -1).length - 1).isEqualTo(2);
    }

    @Test
    @DisplayName("처리하지 못한 예외의 메시지도 코드 블록 안에 넣어 링크나 이미지로 그려지지 않는다")
    void unhandledMessageStaysInCodeBlock() throws Exception {
        RecordingWebhookService service = new RecordingWebhookService(URL);
        service.sendUnhandledExceptionNotification("HttpMessageNotReadableException", "![](http://example.invalid/a.png)", "stack");
        assertThat(sentText(service)).contains("```\n![](http://example.invalid/a.png)\n```");
    }

    @Test
    @DisplayName("전송 중 어떤 런타임 예외가 나도 밖으로 던지지 않는다")
    void swallowsRuntimeException() {
        WebhookService failing = new WebhookService(URL, new ObjectMapper()) {
            @Override
            void post(String body) {
                throw new IllegalStateException("소켓을 열 수 없음");
            }
        };
        assertThatCode(() -> failing.sendDatabaseConstraintError("a", "b", "c")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("값이 null이어도, 주소가 잘못돼도 예외를 던지지 않는다")
    void neverThrows() throws Exception {
        RecordingWebhookService service = new RecordingWebhookService(URL);
        service.sendUnhandledExceptionNotification("NullPointerException", null, null);
        assertThat(sentText(service)).contains("NullPointerException", "없음");

        WebhookService broken = new WebhookService("주소가 아님", new ObjectMapper());
        assertThatCode(() -> broken.sendDatabaseConstraintError("a", "b", "c")).doesNotThrowAnyException();
    }
}
