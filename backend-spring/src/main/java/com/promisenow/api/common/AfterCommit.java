package com.promisenow.api.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** DB 커밋이 끝난 뒤에 해야 하는 일(Redis 반영, WebSocket 전송)을 실행한다. */
@Slf4j
public final class AfterCommit {

    private AfterCommit() {
    }

    /**
     * 트랜잭션 안이면 커밋된 뒤에, 밖이면 바로 실행한다. 롤백되면 실행하지 않는다.
     * DB 변경은 이미 끝난 뒤이므로 실패해도 예외를 던지지 않고 로그만 남긴다.
     */
    public static void run(String description, Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            runSafely(description, action);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                runSafely(description, action);
            }
        });
    }

    private static void runSafely(String description, Runnable action) {
        try {
            action.run();
        } catch (Exception e) {
            log.error("커밋 후 작업 실패: {}", description, e);
        }
    }
}
