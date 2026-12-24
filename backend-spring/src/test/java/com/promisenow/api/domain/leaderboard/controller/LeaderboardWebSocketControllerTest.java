package com.promisenow.api.domain.leaderboard.controller;

import com.promisenow.api.domain.leaderboard.dto.PositionRequestDto;
import com.promisenow.api.domain.leaderboard.repository.RedisLeaderboardRepository;
import com.promisenow.api.domain.leaderboard.service.FixedTimeLeaderboardService;
import com.promisenow.api.domain.leaderboard.support.InMemoryRedisTemplate;
import com.promisenow.api.domain.room.entity.Room;
import com.promisenow.api.domain.room.repository.RoomRepository;
import com.promisenow.api.domain.room.repository.RoomUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LeaderboardWebSocketControllerTest {

    private static final long ROOM_ID = 1L;

    private final RedisTemplate<String, String> redisTemplate = InMemoryRedisTemplate.create();

    @Spy
    private FixedTimeLeaderboardService leaderboardService =
            new FixedTimeLeaderboardService(new RedisLeaderboardRepository(redisTemplate));
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private RoomRepository roomRepository;
    @Mock
    private RoomUserRepository roomUserRepository;
    @InjectMocks
    private LeaderboardWebSocketController controller;

    @BeforeEach
    void setUp() {
        Room room = Room.builder().roomId(ROOM_ID).locationLat(0.0).locationLng(0.0).build();
        when(roomRepository.findById(ROOM_ID)).thenReturn(Optional.of(room));
        lenient().when(roomUserRepository.existsByRoomUserIdAndRoom_RoomId(21L, ROOM_ID)).thenReturn(true);
    }

    @Test
    @DisplayName("참가자의 위치는 순위에 반영하고 방에 알린다")
    void updatesRankingForMember() {
        controller.updateLeaderboard(position(21));

        assertThat(redisTemplate.hasKey("room:1:user:21")).isTrue();
        verify(messagingTemplate).convertAndSend(eq("/topic/leaderboard/1"), any(Object.class));
    }

    @Test
    @DisplayName("방을 나간 사용자의 위치가 늦게 와도 순위에 다시 들어가지 않는다")
    void ignoresPositionFromNonMember() {
        controller.updateLeaderboard(position(22));

        assertThat(redisTemplate.hasKey("room:1:leaderboard")).isFalse();
        assertThat(redisTemplate.hasKey("room:1:user:22")).isFalse();
        verifyNoInteractions(messagingTemplate);
    }

    @Test
    @DisplayName("위치 메시지 하나에 방 조회와 참가자 확인을 한 번씩만 한다")
    void queriesDatabaseTwicePerMessage() {
        controller.updateLeaderboard(position(21));

        verify(roomRepository, times(1)).findById(ROOM_ID);
        verify(roomUserRepository, times(1)).existsByRoomUserIdAndRoom_RoomId(21L, ROOM_ID);
    }

    private PositionRequestDto position(long roomUserId) {
        return PositionRequestDto.builder()
                .roomId(ROOM_ID).roomUserId(roomUserId).lat(0).lng(0.05).online(true).build();
    }
}
