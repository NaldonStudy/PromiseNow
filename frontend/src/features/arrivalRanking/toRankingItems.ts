import type {
  ArrivalRankingItem,
  PositionResponseDto,
} from '../../apis/leaderboard/leaderboard.types';
import type { DetailedInfoResponse } from '../../apis/room/roomuser.types';

/**
 * 서버가 보낸 위치 목록을 화면용 랭킹으로 바꾼다.
 * 순위는 서버가 정렬한 배열 순서를 따르고, 이름과 사진은 roomUserId로 찾는다.
 */
export const toRankingItems = (
  positions: PositionResponseDto[],
  users: DetailedInfoResponse[],
): ArrivalRankingItem[] => {
  const usersById = new Map(users.map((user) => [user.roomUserId, user]));

  return positions.map((position, index) => {
    const user = usersById.get(position.roomUserId);

    return {
      rank: index + 1,
      roomUserId: position.roomUserId,
      name: user?.nickname || '알 수 없음',
      imgUrl: user?.profileImage || undefined,
      progress: Math.round(position.progress),
      distance: Number(position.distance.toFixed(1)),
      speed: Number(position.velocity.toFixed(1)),
      arrived: position.arrived,
      online: position.online,
      estimatedArrivalMinutes: position.estimatedArrivalMinutes,
    };
  });
};

/** 순위에는 있지만 참가자 목록에는 아직 없는 사용자의 roomUserId */
export const findUnknownUserIds = (
  positions: PositionResponseDto[],
  users: DetailedInfoResponse[],
): number[] => {
  const knownIds = new Set(users.map((user) => user.roomUserId));
  return positions.map((position) => position.roomUserId).filter((id) => !knownIds.has(id));
};
