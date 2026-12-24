package com.promisenow.api.domain.leaderboard.support;

import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * DB 없이 Spring의 트랜잭션 처리(전파, rollback-only, 커밋 후 콜백)를 그대로 돌리는 트랜잭션 매니저.
 * 실제 커밋 자리에서는 onCommit으로 정한 동작만 실행한다.
 */
public class TestTransactionManager extends AbstractPlatformTransactionManager {

    private final Tx tx = new Tx();
    private Runnable onCommit = () -> { };

    /** 다음 커밋 순간에 한 번만 실행할 동작 */
    public void onCommit(Runnable action) {
        this.onCommit = action;
    }

    public void failOnCommit() {
        onCommit(() -> {
            throw new TransactionSystemException("commit failed");
        });
    }

    public void execute(Runnable action) {
        new TransactionTemplate(this).executeWithoutResult(status -> action.run());
    }

    /** 대상의 @Transactional이 실제로 적용된 프록시를 만든다. */
    @SuppressWarnings("unchecked")
    public <T> T proxy(T target) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.addAdvice(new TransactionInterceptor(this, new AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }

    @Override
    protected Object doGetTransaction() {
        return tx;
    }

    @Override
    protected boolean isExistingTransaction(Object transaction) {
        return tx.active;
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        tx.active = true;
        tx.rollbackOnly = false;
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        Runnable action = onCommit;
        onCommit = () -> { };
        action.run();
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
    }

    @Override
    protected void doSetRollbackOnly(DefaultTransactionStatus status) {
        tx.rollbackOnly = true;
    }

    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
        tx.active = false;
    }

    private static class Tx implements SmartTransactionObject {
        private boolean active;
        private boolean rollbackOnly;

        @Override
        public boolean isRollbackOnly() {
            return rollbackOnly;
        }

        @Override
        public void flush() {
        }
    }
}
