package com.promisenow.api.domain.leaderboard.service;

import com.promisenow.api.domain.leaderboard.dto.PositionResponseDto;

import java.util.List;

public interface LeaderboardService {
    double updateLeaderboard(long roomId, long roomUserId,
                             double lat, double lng, boolean online,
                             double goalLat, double goalLng);
    List<PositionResponseDto> getLeaderboard(long roomId, double goalLat, double goalLng, int topN);

    /** 방을 나간 사용자의 순위, 도착 순서, 위치, 온라인 상태를 지운다. */
    void removeUser(long roomId, long roomUserId);

    /** 삭제된 방의 리더보드 데이터를 모두 지운다. */
    void removeRoom(long roomId);

    Long getLeaderboardSize(String leaderboardKey);
}