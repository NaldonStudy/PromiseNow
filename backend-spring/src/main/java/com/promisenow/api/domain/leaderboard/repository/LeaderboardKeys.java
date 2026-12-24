package com.promisenow.api.domain.leaderboard.repository;

/** 리더보드가 쓰는 Redis 키 */
public final class LeaderboardKeys {

    private LeaderboardKeys() {
    }

    /** 순위 Sorted Set */
    public static String leaderboard(long roomId) {
        return "room:" + roomId + ":leaderboard";
    }

    /** 도착 순서 Sorted Set */
    public static String arrivalOrder(long roomId) {
        return "room:" + roomId + ":arrivalOrder";
    }

    /** 사용자 위치 Hash */
    public static String user(long roomId, long roomUserId) {
        return "room:" + roomId + ":user:" + roomUserId;
    }

    /** 사용자 온라인 상태 */
    public static String online(long roomId, long roomUserId) {
        return user(roomId, roomUserId) + ":online";
    }
}
