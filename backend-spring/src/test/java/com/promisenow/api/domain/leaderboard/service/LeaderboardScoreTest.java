package com.promisenow.api.domain.leaderboard.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LeaderboardScoreTest {

    private static final long ARRIVED_AT = 1_700_000_000_000L;

    @Test
    @DisplayName("1ms라도 먼저 도착한 사용자의 점수가 더 높다")
    void earlierArrivalScoresHigher() {
        assertThat(LeaderboardScore.arrived(ARRIVED_AT))
                .isGreaterThan(LeaderboardScore.arrived(ARRIVED_AT + 1));
    }

    @Test
    @DisplayName("도착한 사용자의 점수는 이동 중인 사용자보다 항상 높다")
    void arrivedScoresHigherThanMoving() {
        assertThat(LeaderboardScore.arrived(ARRIVED_AT)).isGreaterThan(LeaderboardScore.moving(100));
    }

    @Test
    @DisplayName("아무리 멀어져도 위치를 보낸 사용자는 아직 보내지 않은 사용자보다 높다")
    void movingScoresHigherThanNotStarted() {
        assertThat(LeaderboardScore.moving(-1e12)).isGreaterThan(LeaderboardScore.NOT_STARTED);
    }
}
