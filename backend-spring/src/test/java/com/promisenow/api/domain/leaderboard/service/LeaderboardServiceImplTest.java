package com.promisenow.api.domain.leaderboard.service;

import com.promisenow.api.domain.leaderboard.dto.PositionResponseDto;
import com.promisenow.api.domain.leaderboard.repository.RedisLeaderboardRepository;
import com.promisenow.api.domain.leaderboard.support.InMemoryRedisTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 위치 갱신부터 순위 조회까지의 순서를 검증한다.
 * 목적지는 (0, 0)이고 경도만 바꾼다. 적도에서 경도 0.01도는 약 1.1km다.
 */
class LeaderboardServiceImplTest {

    private static final long ROOM_ID = 1L;
    private static final double START_LNG = 0.1;

    private FixedTimeLeaderboardService service;

    @BeforeEach
    void setUp() {
        service = new FixedTimeLeaderboardService(new RedisLeaderboardRepository(InMemoryRedisTemplate.create()));
    }

    @Test
    @DisplayName("진행률이 높은 사용자가 위에 온다")
    void ordersMovingUsersByProgress() {
        move(11, START_LNG, 0.06); // 40%
        move(12, START_LNG, 0.01); // 90%
        move(13, START_LNG, 0.09); // 10%
        move(14, START_LNG, 0.03); // 70%

        assertThat(rankedIds(20)).containsExactly(12L, 14L, 11L, 13L);
    }

    @Test
    @DisplayName("위치가 갱신되면 순위도 바뀐다")
    void reordersAfterPositionUpdate() {
        move(11, START_LNG, 0.06);
        move(12, START_LNG, 0.05);
        assertThat(rankedIds(20)).containsExactly(12L, 11L);

        update(11, 0.02);
        assertThat(rankedIds(20)).containsExactly(11L, 12L);
    }

    @Test
    @DisplayName("인원보다 적게 요청하면 진행률이 높은 사용자가 남는다")
    void limitsToTopUsers() {
        move(11, START_LNG, 0.06);
        move(12, START_LNG, 0.01);
        move(13, START_LNG, 0.09);

        assertThat(rankedIds(2)).containsExactly(12L, 11L);
    }

    @Test
    @DisplayName("도착한 사용자는 이동 중인 사용자보다 위에, 먼저 도착한 순서로 온다")
    void ordersArrivedUsersByArrivalTime() {
        move(11, START_LNG, 0.0025); // 이동 중, 97.5%
        move(12, 0.01, 0.0017);      // 먼저 도착, 목적지 200m 안에 막 들어섬
        service.advanceMillis(1);
        move(13, START_LNG, 0.0);    // 1ms 뒤에 목적지 정중앙으로 도착

        // 점수가 같으면 Redis가 13을 앞에 두므로, 도착 시각을 점수에 써야만 12가 앞에 온다
        assertThat(rankedIds(20)).containsExactly(12L, 13L, 11L);
    }

    @Test
    @DisplayName("목적지 근처에서 출발해 진행률이 0이어도 도착했으면 위에 온다")
    void ranksUserWhoStartedAtDestinationAsArrived() {
        move(11, START_LNG, 0.05);
        update(12, 0.001); // 첫 위치가 이미 도착 반경 안

        assertThat(rankedIds(20)).containsExactly(12L, 11L);
    }

    @Test
    @DisplayName("도착하면 200m 안의 어디에 있든 진행률이 100이 된다")
    void setsProgressTo100OnArrival() {
        move(11, 0.01, 0.0017); // 거리로 계산하면 83%
        update(12, 0.001);      // 첫 위치가 이미 도착 반경 안이라 거리로 계산하면 0%
        move(13, START_LNG, 0.05);

        assertThat(service.getLeaderboard(ROOM_ID, 0, 0, 20))
                .filteredOn(PositionResponseDto::isArrived)
                .hasSize(2)
                .extracting(PositionResponseDto::getProgress)
                .containsOnly(100.0);
    }

    private void move(long roomUserId, double startLng, double currentLng) {
        update(roomUserId, startLng);
        update(roomUserId, currentLng);
    }

    private void update(long roomUserId, double lng) {
        service.updateLeaderboard(ROOM_ID, roomUserId, 0, lng, true, 0, 0);
    }

    private List<Long> rankedIds(int topN) {
        return service.getLeaderboard(ROOM_ID, 0, 0, topN).stream()
                .map(PositionResponseDto::getRoomUserId)
                .toList();
    }
}
