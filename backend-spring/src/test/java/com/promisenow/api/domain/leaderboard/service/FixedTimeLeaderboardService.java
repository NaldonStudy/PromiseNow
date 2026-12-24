package com.promisenow.api.domain.leaderboard.service;

import com.promisenow.api.domain.leaderboard.repository.LeaderboardRepository;

/** 시각을 테스트가 정하는 LeaderboardServiceImpl */
public class FixedTimeLeaderboardService extends LeaderboardServiceImpl {

    private long now = 1_700_000_000_000L;

    public FixedTimeLeaderboardService(LeaderboardRepository leaderboardRepository) {
        super(leaderboardRepository);
    }

    public void advanceMillis(long millis) {
        now += millis;
    }

    @Override
    long currentTimeMillis() {
        return now;
    }
}
