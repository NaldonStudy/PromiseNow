package com.promisenow.api.domain.leaderboard.service;

/**
 * 리더보드 Sorted Set에 넣는 점수. 점수가 높을수록 순위가 높다.
 * 도착한 사용자(먼저 도착한 순) > 이동 중인 사용자(진행률 순) > 아직 위치를 보내지 않은 사용자
 *
 * 도착자 우선과 도착 순서는 최초 구현의 규칙을 복원한 것이다.
 * 이동 중인 사용자의 기준(진행률)은 이 클래스를 만들기 직전 코드가 저장하던 값을 유지했다.
 */
public final class LeaderboardScore {

    /** 참가만 하고 아직 위치를 보내지 않은 사용자의 점수 */
    public static final double NOT_STARTED = -1_000_000;

    // 현재 시각(ms, 약 1.8조)보다 커서 도착 점수가 항상 진행률보다 크다
    private static final double ARRIVAL_BASE = 10_000_000_000_000.0;

    private LeaderboardScore() {
    }

    /** 이동 중인 사용자의 점수. 진행률은 최대 100이고, 출발지보다 멀어지면 음수가 된다. */
    public static double moving(double progress) {
        return Math.max(progress, NOT_STARTED + 1);
    }

    /** 도착한 사용자의 점수. 일찍 도착할수록 크다. */
    public static double arrived(long arrivedAtMillis) {
        return ARRIVAL_BASE - arrivedAtMillis;
    }
}
