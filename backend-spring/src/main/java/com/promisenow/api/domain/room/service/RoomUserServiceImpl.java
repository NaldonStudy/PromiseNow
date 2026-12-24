package com.promisenow.api.domain.room.service;

import com.promisenow.api.common.AfterCommit;
import com.promisenow.api.common.AppException;
import com.promisenow.api.common.ErrorCode;
import com.promisenow.api.common.FileUploadConstants;
import com.promisenow.api.infrastructure.file.dto.FileUploadRequest;
import com.promisenow.api.infrastructure.file.service.FileUploadService;
import com.promisenow.api.domain.room.dto.RoomUserRequestDto.*;
import com.promisenow.api.domain.room.dto.RoomUserResponseDto.*;
import com.promisenow.api.domain.room.entity.Room;
import com.promisenow.api.domain.room.entity.RoomUser;
import com.promisenow.api.domain.room.repository.RoomRepository;
import com.promisenow.api.domain.room.repository.RoomUserRepository;
import com.promisenow.api.domain.user.entity.User;
import com.promisenow.api.domain.user.repository.UserRepository;
import com.promisenow.api.domain.leaderboard.repository.LeaderboardKeys;
import com.promisenow.api.domain.leaderboard.repository.LeaderboardRepository;
import com.promisenow.api.domain.leaderboard.service.LeaderboardScore;
import com.promisenow.api.domain.leaderboard.service.LeaderboardService;
import com.promisenow.api.domain.leaderboard.dto.PositionResponseDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class RoomUserServiceImpl implements RoomUserService {

    private final RoomRepository roomRepository;
    private final RoomUserRepository roomUserRepository;
    private final UserRepository userRepository;
    private final FileUploadService fileUploadService;
    private final LeaderboardRepository leaderboardRepository;
    private final LeaderboardService leaderboardService;
    private final SimpMessagingTemplate messagingTemplate;


    // ---------- 공통 헬퍼 ----------
    private Room findRoomOrThrow(Long roomId) {
        return roomRepository.findById(roomId)
                .orElseThrow(() -> new AppException(ErrorCode.ROOM_NOT_FOUND));
    }

    private User findUserOrThrow(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_FOUND));
    }

    private RoomUser findRoomUserOrThrow(Long roomId, Long userId) {
        return roomUserRepository.findByRoom_RoomIdAndUser_UserId(roomId, userId)
                .orElseThrow(() -> new AppException(ErrorCode.ROOM_USER_NOT_FOUND));
    }

    // DB 커밋 뒤에 순위를 바꾸고, 바뀐 순위를 방 참가자들에게 WebSocket으로 전송
    private void updateRankingAfterCommit(Room room, String description, Runnable rankingChange) {
        long roomId = room.getRoomId();
        Double locationLat = room.getLocationLat();
        Double locationLng = room.getLocationLng();

        AfterCommit.run(description + ": roomId=" + roomId, () -> {
            rankingChange.run();

            if (locationLat == null || locationLng == null) {
                return;
            }
            List<PositionResponseDto> currentLeaderboard = leaderboardService.getLeaderboard(
                    roomId,
                    locationLat,
                    locationLng,
                    100 // 충분히 큰 수로 설정
            );
            messagingTemplate.convertAndSend("/topic/leaderboard/" + roomId, currentLeaderboard);
        });
    }

    // 방에 초대코드로 참가
    @Override
    public JoinInfoResponse joinRoomByInviteCode(JoinRequest request) {
        Room room = roomRepository.findByInviteCode(request.getInviteCode())
                .orElseThrow(() -> new AppException(ErrorCode.INVITECODE_NOT_ALLOWED));

        int currentCount = roomUserRepository.countActiveUsersExcludingBot(room.getRoomId());

        // 피노(챗봇)제외 9명이 최대 인원
        if(currentCount >= 9) {
            throw new AppException(ErrorCode.ROOM_CAPACITY_EXCEEDED);
        }

        if (roomUserRepository.existsByRoom_RoomIdAndUser_UserId(room.getRoomId(), request.getUserId())) {
            throw new AppException(ErrorCode.USER_ALREADY_JOINED);
        }

        User user = findUserOrThrow(request.getUserId());

        RoomUser roomUser = RoomUser.builder()
                .room(room)
                .user(user)
                .nickname(request.getNickname())
                .isAgreed(true)
                .build();
        roomUserRepository.save(roomUser);


        // 위치를 보내기 전까지 리더보드 맨 아래에 배치하고 기존 사용자들에게 알림
        long roomUserId = roomUser.getRoomUserId();
        updateRankingAfterCommit(room, "참가자 순위 추가", () ->
                leaderboardRepository.addToLeaderboard(LeaderboardKeys.leaderboard(room.getRoomId()),
                        String.valueOf(roomUserId), LeaderboardScore.NOT_STARTED));

        return new JoinInfoResponse(
                room.getRoomId(),
                roomUser.getRoomUserId(),
                room.getRoomTitle(),
                request.getNickname()
                );
    }

    @Override
    public void quitRoom(Long roomId, Long userId) {
        RoomUser roomUser = findRoomUserOrThrow(roomId, userId);
        roomUserRepository.delete(roomUser);

        // 순위에서 제거하고 남은 참가자들에게 알림
        long roomUserId = roomUser.getRoomUserId();
        updateRankingAfterCommit(roomUser.getRoom(), "퇴장한 사용자 순위 제거", () ->
                leaderboardService.removeUser(roomId, roomUserId));
    }

    // 방에 들어와있는 사람들의 닉네임과 이미지 확인
    @Override
    public List<SimpleInfoResponse> getRoomUsers(Long roomId) {
        findRoomOrThrow(roomId);

        List<RoomUser> roomUsers = roomUserRepository.findByRoom_RoomId(roomId);

        if (roomUsers.isEmpty()) {
            throw new AppException(ErrorCode.ROOM_USER_NOT_FOUND);  // 예외 처리
        }

        return roomUsers.stream()
                .map(ru -> new SimpleInfoResponse(ru.getNickname(), ru.getProfileImage()))
                .collect(Collectors.toList());
    }

    // 방에 들어와있는 사람들의 상세 정보 확인 (roomUserId 포함)
    @Override
    public List<DetailedInfoResponse> getRoomUsersDetailed(Long roomId) {
        findRoomOrThrow(roomId);

        List<RoomUser> roomUsers = roomUserRepository.findByRoom_RoomId(roomId);

        if (roomUsers.isEmpty()) {
            throw new AppException(ErrorCode.ROOM_USER_NOT_FOUND);  // 예외 처리
        }

        return roomUsers.stream()
                .map(ru -> new DetailedInfoResponse(ru.getRoomUserId(), ru.getNickname(), ru.getProfileImage()))
                .collect(Collectors.toList());
    }

    @Override
    public RoomUserMyInfoResponseDto getMyRoomUserInfo(Long roomId, Long userId) {
        RoomUser roomUser = findRoomUserOrThrow(roomId, userId);

        return new RoomUserMyInfoResponseDto(
                roomUser.getRoomUserId(),
                roomUser.getNickname(),
                roomUser.getProfileImage()
        );
    }

    @Override
    public void updateAlarm(Long roomId, Long userId, boolean isAgreed) {
        RoomUser roomUser = findRoomUserOrThrow(roomId, userId);

        roomUser.updateAlarm(isAgreed);
    }

    @Override
    public boolean getAlarmAgreement(Long roomId, Long userId) {
        RoomUser roomUser = findRoomUserOrThrow(roomId, userId);

        return roomUser.getIsAgreed();
    }

    @Override
    public void updateNickname(Long roomId, Long userId, String newNickname) {
        RoomUser roomUser = findRoomUserOrThrow(roomId, userId);
        roomUser.updateNickname(newNickname);
    }


    @Override
    public String updateProfileImage(Long roomId, Long userId, MultipartFile file) {
        RoomUser roomUser = findRoomUserOrThrow(roomId, userId);

        FileUploadRequest request = new FileUploadRequest(file);
        String imageUrl = fileUploadService.uploadFileAndGetUrl(request, FileUploadConstants.FILE_TYPE_PROFILE);

        roomUser.updateProfileImage(imageUrl);
        return imageUrl;
    }



} 