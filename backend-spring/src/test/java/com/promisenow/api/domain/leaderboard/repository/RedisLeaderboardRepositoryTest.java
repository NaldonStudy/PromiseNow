package com.promisenow.api.domain.leaderboard.repository;

import com.promisenow.api.domain.leaderboard.support.InMemoryRedisTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedisLeaderboardRepositoryTest {

    private static final String KEY = "room:1:leaderboard";

    private RedisLeaderboardRepository repository;

    @BeforeEach
    void setUp() {
        repository = new RedisLeaderboardRepository(InMemoryRedisTemplate.create());
        repository.addToLeaderboard(KEY, "11", 40.0);
        repository.addToLeaderboard(KEY, "12", 90.0);
        repository.addToLeaderboard(KEY, "13", 10.0);
        repository.addToLeaderboard(KEY, "14", 70.0);
    }

    @Test
    @DisplayName("점수가 높은 사용자부터 순서대로 돌려준다")
    void returnsUsersFromHighestScore() {
        assertThat(repository.getTopUsers(KEY, 4))
                .containsExactly("12", "14", "11", "13");
    }

    @Test
    @DisplayName("상위 N명만 요청하면 점수가 높은 N명을 돌려준다")
    void returnsOnlyTopN() {
        assertThat(repository.getTopUsers(KEY, 2))
                .containsExactly("12", "14");
    }

    @Test
    @DisplayName("리더보드가 없으면 빈 결과를 돌려준다")
    void returnsEmptyWhenBoardDoesNotExist() {
        assertThat(repository.getTopUsers("room:2:leaderboard", 3)).isEmpty();
    }
}
