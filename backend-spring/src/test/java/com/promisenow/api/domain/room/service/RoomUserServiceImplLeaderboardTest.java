package com.promisenow.api.domain.room.service;

import com.promisenow.api.domain.leaderboard.dto.PositionResponseDto;
import com.promisenow.api.domain.leaderboard.repository.RedisLeaderboardRepository;
import com.promisenow.api.domain.leaderboard.service.FixedTimeLeaderboardService;
import com.promisenow.api.domain.leaderboard.service.LeaderboardService;
import com.promisenow.api.domain.leaderboard.support.InMemoryRedisTemplate;
import com.promisenow.api.domain.leaderboard.support.TestTransactionManager;
import com.promisenow.api.domain.room.dto.RoomUserRequestDto.JoinRequest;
import com.promisenow.api.domain.room.entity.Room;
import com.promisenow.api.domain.room.entity.RoomUser;
import com.promisenow.api.domain.room.repository.RoomRepository;
import com.promisenow.api.domain.room.repository.RoomUserRepository;
import com.promisenow.api.domain.user.entity.User;
import com.promisenow.api.domain.user.repository.UserRepository;
import com.promisenow.api.infrastructure.file.service.FileUploadService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionSystemException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 방 참가와 퇴장이 도착 순위에 반영되는지 검증한다. 목적지는 (0, 0)이다. */
class RoomUserServiceImplLeaderboardTest {

    private static final long ROOM_ID = 1L;
    private static final long USER_ID = 5L;
    private static final long NEW_MEMBER_ID = 22L;

    private final TestTransactionManager transaction = new TestTransactionManager();
    private final RedisTemplate<String, String> redisTemplate = InMemoryRedisTemplate.create();
    private final RedisLeaderboardRepository leaderboardRepository =
            spy(new RedisLeaderboardRepository(redisTemplate));
    private final LeaderboardService leaderboardService =
            transaction.<LeaderboardService>proxy(new FixedTimeLeaderboardService(leaderboardRepository));
    private final RoomRepository roomRepository = mock(RoomRepository.class);
    private final RoomUserRepository roomUserRepository = mock(RoomUserRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);

    private final Room room = Room.builder().roomId(ROOM_ID).locationLat(0.0).locationLng(0.0).build();

    private RoomUserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new RoomUserServiceImpl(roomRepository, roomUserRepository, userRepository,
                mock(FileUploadService.class), leaderboardRepository, leaderboardService, messagingTemplate);
    }

    @Test
    @DisplayName("방금 참가해 위치가 없는 사용자는 멀어지고 있는 사용자보다도 아래에 온다")
    void placesNewMemberAtTheBottom() {
        move(23, 0.05); // 절반을 왔다
        move(21, 0.2);  // 출발지보다 더 멀어졌다

        transaction.execute(this::join);

        assertThat(rankedIds()).containsExactly(23L, 21L, NEW_MEMBER_ID);
        assertThat(broadcastIds()).containsExactly(23L, 21L, NEW_MEMBER_ID);
    }

    @Test
    @DisplayName("방을 나가면 순위에서 빠지고, 남은 참가자에게 바뀐 순위가 전달된다")
    void removesMemberFromRankingOnQuit() {
        move(23, 0.02);
        move(21, 0.01);
        move(22, 0.05);

        transaction.execute(() -> quit(21));

        assertThat(rankedIds()).containsExactly(23L, 22L);
        assertThat(broadcastIds()).containsExactly(23L, 22L);
    }

    @Test
    @DisplayName("도착한 사용자가 나가면 위치, 온라인 상태, 도착 순서도 지워진다")
    void deletesStoredDataOnQuit() {
        move(21, 0.0);
        assertThat(redisTemplate.hasKey("room:1:arrivalOrder")).isTrue();
        assertThat(redisTemplate.hasKey("room:1:user:21")).isTrue();
        assertThat(redisTemplate.hasKey("room:1:user:21:online")).isTrue();

        transaction.execute(() -> quit(21));

        assertThat(redisTemplate.hasKey("room:1:leaderboard")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:arrivalOrder")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:user:21")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:user:21:online")).isFalse();
    }

    @Test
    @DisplayName("트랜잭션 밖에서 호출하면 바로 순위에 반영한다")
    void appliesImmediatelyWithoutTransaction() {
        move(23, 0.02);
        move(21, 0.01);

        quit(21);

        assertThat(rankedIds()).containsExactly(23L);
        assertThat(broadcastIds()).containsExactly(23L);
    }

    @Test
    @DisplayName("퇴장이 커밋되기 전에는 순위를 바꾸거나 알리지 않는다")
    void quitWaitsForCommit() {
        move(23, 0.02);
        move(21, 0.01);
        transaction.onCommit(() -> {
            assertThat(leaderboardRepository.getTopUsers("room:1:leaderboard", 20)).containsExactly("21", "23");
            verifyNoInteractions(messagingTemplate);
        });

        transaction.execute(() -> quit(21));

        assertThat(rankedIds()).containsExactly(23L);
    }

    @Test
    @DisplayName("참가가 커밋되기 전에는 순위에 넣거나 알리지 않는다")
    void joinWaitsForCommit() {
        transaction.onCommit(() -> {
            assertThat(redisTemplate.hasKey("room:1:leaderboard")).isFalse();
            verifyNoInteractions(messagingTemplate);
        });

        transaction.execute(this::join);

        assertThat(rankedIds()).containsExactly(NEW_MEMBER_ID);
    }

    @Test
    @DisplayName("퇴장 커밋이 실패하면 순위는 그대로다")
    void keepsRankingWhenQuitCommitFails() {
        move(23, 0.02);
        move(21, 0.0);
        transaction.failOnCommit();

        assertThatThrownBy(() -> transaction.execute(() -> quit(21)))
                .isInstanceOf(TransactionSystemException.class);

        assertThat(rankedIds()).containsExactly(21L, 23L);
        assertThat(redisTemplate.hasKey("room:1:user:21")).isTrue();
        assertThat(redisTemplate.hasKey("room:1:arrivalOrder")).isTrue();
        verifyNoInteractions(messagingTemplate);
    }

    @Test
    @DisplayName("DB에서 참가자를 지우지 못하면 순위는 그대로다")
    void keepsRankingWhenDeleteFails() {
        move(21, 0.01);
        doThrow(new DataIntegrityViolationException("fk")).when(roomUserRepository).delete(any(RoomUser.class));

        assertThatThrownBy(() -> transaction.execute(() -> quit(21)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(rankedIds()).containsExactly(21L);
        verifyNoInteractions(messagingTemplate);
    }

    @Test
    @DisplayName("커밋 뒤 Redis 정리가 실패해도 퇴장은 성공한다")
    void quitSucceedsWhenRedisCleanupFails() {
        doThrow(new RuntimeException("redis down")).when(leaderboardRepository).removeUser(anyString(), anyString());
        doThrow(new RuntimeException("redis down")).when(leaderboardRepository).deleteKeys(anyCollection());

        assertThatCode(() -> transaction.execute(() -> quit(21))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("커밋 뒤 Redis 추가가 실패해도 참가는 성공한다")
    void joinSucceedsWhenRedisAddFails() {
        doThrow(new RuntimeException("redis down")).when(leaderboardRepository)
                .addToLeaderboard(anyString(), anyString(), anyDouble());

        assertThatCode(() -> transaction.execute(this::join)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("순위 조회가 실패해도 트랜잭션이 롤백되지 않는다")
    void doesNotRollBackWhenRankingQueryFails() {
        doThrow(new RuntimeException("redis down")).when(leaderboardRepository).getTopUsers(anyString(), anyInt());

        assertThatCode(() -> transaction.execute(this::join)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("순위 전송이 실패해도 참가는 성공한다")
    void joinSucceedsWhenBroadcastFails() {
        doThrow(new MessageDeliveryException("broker down")).when(messagingTemplate)
                .convertAndSend(anyString(), any(Object.class));

        assertThatCode(() -> transaction.execute(this::join)).doesNotThrowAnyException();
        assertThat(rankedIds()).containsExactly(NEW_MEMBER_ID);
    }

    private void move(long roomUserId, double currentLng) {
        leaderboardService.updateLeaderboard(ROOM_ID, roomUserId, 0, 0.1, true, 0, 0);
        leaderboardService.updateLeaderboard(ROOM_ID, roomUserId, 0, currentLng, true, 0, 0);
    }

    private void join() {
        when(roomRepository.findByInviteCode("code")).thenReturn(Optional.of(room));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(mock(User.class)));
        when(roomUserRepository.save(any(RoomUser.class))).thenAnswer(call -> {
            RoomUser saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "roomUserId", NEW_MEMBER_ID);
            return saved;
        });
        JoinRequest request = mock(JoinRequest.class);
        when(request.getInviteCode()).thenReturn("code");
        when(request.getUserId()).thenReturn(USER_ID);
        when(request.getNickname()).thenReturn("new-member");
        service.joinRoomByInviteCode(request);
    }

    private void quit(long roomUserId) {
        RoomUser roomUser = RoomUser.builder().roomUserId(roomUserId).room(room).build();
        when(roomUserRepository.findByRoom_RoomIdAndUser_UserId(ROOM_ID, USER_ID)).thenReturn(Optional.of(roomUser));
        service.quitRoom(ROOM_ID, USER_ID);
    }

    private List<Long> rankedIds() {
        return leaderboardService.getLeaderboard(ROOM_ID, 0, 0, 20).stream()
                .map(PositionResponseDto::getRoomUserId)
                .toList();
    }

    @SuppressWarnings("unchecked")
    private List<Long> broadcastIds() {
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/leaderboard/1"), payload.capture());
        return ((List<PositionResponseDto>) payload.getValue()).stream()
                .map(PositionResponseDto::getRoomUserId)
                .toList();
    }
}
