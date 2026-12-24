package com.promisenow.api.domain.room.service;

import com.promisenow.api.domain.leaderboard.repository.RedisLeaderboardRepository;
import com.promisenow.api.domain.leaderboard.service.FixedTimeLeaderboardService;
import com.promisenow.api.domain.leaderboard.service.LeaderboardService;
import com.promisenow.api.domain.leaderboard.support.InMemoryRedisTemplate;
import com.promisenow.api.domain.leaderboard.support.TestTransactionManager;
import com.promisenow.api.domain.room.entity.Room;
import com.promisenow.api.domain.room.entity.RoomUser;
import com.promisenow.api.domain.room.repository.RoomRepository;
import com.promisenow.api.domain.room.repository.RoomUserRepository;
import com.promisenow.api.domain.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.transaction.TransactionSystemException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class RoomServiceImplLeaderboardTest {

    private final TestTransactionManager transaction = new TestTransactionManager();
    private final RedisTemplate<String, String> redisTemplate = InMemoryRedisTemplate.create();
    private final RedisLeaderboardRepository leaderboardRepository =
            spy(new RedisLeaderboardRepository(redisTemplate));
    private final LeaderboardService leaderboardService =
            transaction.<LeaderboardService>proxy(new FixedTimeLeaderboardService(leaderboardRepository));
    private final RoomRepository roomRepository = mock(RoomRepository.class);
    private final RoomUserRepository roomUserRepository = mock(RoomUserRepository.class);
    private final RoomServiceImpl service = new RoomServiceImpl(
            roomRepository, roomUserRepository, mock(UserRepository.class), leaderboardService);

    @BeforeEach
    void setUp() {
        Room room = Room.builder().roomId(1L).build();
        when(roomRepository.findById(1L)).thenReturn(Optional.of(room));
        when(roomUserRepository.findByRoom_RoomId(1L))
                .thenReturn(List.of(RoomUser.builder().roomUserId(21L).room(room).build()));
        leaderboardService.updateLeaderboard(1L, 21, 0, 0, true, 0, 0);
        leaderboardService.updateLeaderboard(2L, 31, 0, 0, true, 0, 0);
    }

    @Test
    @DisplayName("방을 삭제하면 커밋된 뒤에 그 방의 리더보드 데이터만 지워진다")
    void deletesLeaderboardDataAfterCommit() {
        transaction.onCommit(() -> assertThat(redisTemplate.hasKey("room:1:leaderboard")).isTrue());

        transaction.execute(() -> service.deleteRoom(1L));

        assertThat(redisTemplate.hasKey("room:1:leaderboard")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:arrivalOrder")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:user:21")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:user:21:online")).isFalse();
        assertThat(redisTemplate.hasKey("room:2:leaderboard")).isTrue();
        assertThat(redisTemplate.hasKey("room:2:user:31")).isTrue();
    }

    @Test
    @DisplayName("방 삭제 커밋이 실패하면 리더보드 데이터는 그대로다")
    void keepsLeaderboardDataWhenCommitFails() {
        transaction.failOnCommit();

        assertThatThrownBy(() -> transaction.execute(() -> service.deleteRoom(1L)))
                .isInstanceOf(TransactionSystemException.class);

        assertThat(redisTemplate.hasKey("room:1:leaderboard")).isTrue();
        assertThat(redisTemplate.hasKey("room:1:user:21")).isTrue();
    }

    @Test
    @DisplayName("커밋 뒤 Redis 정리가 실패해도 방 삭제는 성공한다")
    void succeedsWhenRedisCleanupFails() {
        doThrow(new RuntimeException("redis down")).when(leaderboardRepository).deleteKeys(anyCollection());

        assertThatCode(() -> transaction.execute(() -> service.deleteRoom(1L))).doesNotThrowAnyException();
    }
}
