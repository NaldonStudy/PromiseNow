package com.promisenow.api.domain.leaderboard.controller;

import com.promisenow.api.domain.leaderboard.dto.PositionRequestDto;
import com.promisenow.api.domain.leaderboard.dto.PositionResponseDto;
import com.promisenow.api.domain.leaderboard.repository.LeaderboardKeys;
import com.promisenow.api.domain.leaderboard.service.LeaderboardService;
import com.promisenow.api.domain.room.entity.Room;
import com.promisenow.api.domain.room.repository.RoomRepository;
import com.promisenow.api.domain.room.repository.RoomUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;
import java.util.List;


@Slf4j
@Controller
@RequiredArgsConstructor
public class LeaderboardWebSocketController {

    private final LeaderboardService leaderboardService;
    private final SimpMessagingTemplate messagingTemplate;
    private final RoomRepository roomRepository;
    private final RoomUserRepository roomUserRepository;

    @MessageMapping("/leaderboard/update")
    public void updateLeaderboard(PositionRequestDto message) {
        log.info("위치 업데이트 수신: roomId={}, roomUserId={}, lat={}, lng={}", 
                message.getRoomId(), message.getRoomUserId(), message.getLat(), message.getLng());
        
        try {
            Room room = roomRepository.findById(message.getRoomId())
                    .orElseThrow(() -> new IllegalArgumentException("방이 존재하지 않습니다"));

            // 방의 목적지 위치 정보가 없는 경우 처리
            if (room.getLocationLat() == null || room.getLocationLng() == null) {
                log.warn("방의 목적지 위치 정보가 설정되지 않음: roomId={}", room.getRoomId());
                return; // 위치 정보가 없으면 리더보드 업데이트를 건너뜀
            }

            // 방을 나간 뒤 늦게 도착한 위치로 순위에 다시 들어가지 않게 한다
            if (!roomUserRepository.existsByRoomUserIdAndRoom_RoomId(message.getRoomUserId(), message.getRoomId())) {
                log.warn("방 참가자가 아닌 위치 업데이트 무시: roomId={}, roomUserId={}",
                        message.getRoomId(), message.getRoomUserId());
                return;
            }

            // 리더보드 갱신 (속도 반환값 사용 안 하면 생략 가능)
            double velocity = leaderboardService.updateLeaderboard(
                    message.getRoomId(),
                    message.getRoomUserId(),
                    message.getLat(),
                    message.getLng(),
                    message.isOnline(),
                    room.getLocationLat(),
                    room.getLocationLng()
            );
            
            Long totalUsers = leaderboardService.getLeaderboardSize(
                    LeaderboardKeys.leaderboard(message.getRoomId()));

            // 최신 리더보드(온라인 유저만) 조회
            List<PositionResponseDto> board = leaderboardService.getLeaderboard(
                    message.getRoomId(),
                    room.getLocationLat(),
                    room.getLocationLng(),
                    totalUsers.intValue()
            );
            
            // 그대로 push (불필요한 변환 삭제)
            messagingTemplate.convertAndSend("/topic/leaderboard/" + message.getRoomId(), board);
            
        } catch (Exception e) {
            log.error("위치 업데이트 처리 중 오류 발생", e);
        }
    }
}