package com.promisenow.api.domain.leaderboard.support;

import org.mockito.Mockito;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;

/**
 * 실제 Redis 없이 리더보드 순서를 검증하기 위한 RedisTemplate 대역.
 * Sorted Set의 규칙(점수순 정렬, 같은 점수는 멤버 사전순)만 메모리에서 흉내 낸다.
 */
public final class InMemoryRedisTemplate {

    private InMemoryRedisTemplate() {
    }

    @SuppressWarnings("unchecked")
    public static RedisTemplate<String, String> create() {
        Map<String, Map<String, Double>> zSets = new HashMap<>();
        Map<String, Map<Object, Object>> hashes = new HashMap<>();
        Map<String, String> values = new HashMap<>();

        RedisTemplate<String, String> template = Mockito.mock(RedisTemplate.class);
        ZSetOperations<String, String> zSetOps = Mockito.mock(ZSetOperations.class);
        HashOperations<String, Object, Object> hashOps = Mockito.mock(HashOperations.class);
        ValueOperations<String, String> valueOps = Mockito.mock(ValueOperations.class);

        doReturn(zSetOps).when(template).opsForZSet();
        doReturn(hashOps).when(template).opsForHash();
        doReturn(valueOps).when(template).opsForValue();

        lenient().when(zSetOps.add(anyString(), anyString(), anyDouble())).thenAnswer(call -> {
            Map<String, Double> zSet = zSets.computeIfAbsent(call.getArgument(0), key -> new HashMap<>());
            return zSet.put(call.getArgument(1), call.getArgument(2)) == null;
        });
        lenient().when(zSetOps.zCard(anyString())).thenAnswer(call ->
                (long) zSets.getOrDefault(call.<String>getArgument(0), Map.of()).size());
        lenient().when(zSetOps.range(anyString(), anyLong(), anyLong())).thenAnswer(call ->
                slice(ascending(zSets.get(call.<String>getArgument(0))), call.getArgument(1), call.getArgument(2)));
        lenient().when(zSetOps.reverseRange(anyString(), anyLong(), anyLong())).thenAnswer(call -> {
            List<String> members = ascending(zSets.get(call.<String>getArgument(0)));
            Collections.reverse(members);
            return slice(members, call.getArgument(1), call.getArgument(2));
        });

        lenient().when(zSetOps.remove(anyString(), any(Object[].class))).thenAnswer(call -> {
            Map<String, Double> zSet = zSets.getOrDefault(call.<String>getArgument(0), new HashMap<>());
            return Stream.of(call.getArguments()).skip(1)
                    .filter(member -> zSet.remove(member) != null)
                    .count();
        });

        doAnswer(call -> {
            hashes.computeIfAbsent(call.getArgument(0), key -> new HashMap<>()).putAll(call.getArgument(1));
            return null;
        }).when(hashOps).putAll(anyString(), anyMap());
        // 없는 키를 조회하면 실제 Redis처럼 빈 맵을 돌려준다
        lenient().when(hashOps.entries(anyString())).thenAnswer(call ->
                new HashMap<>(hashes.getOrDefault(call.<String>getArgument(0), Map.of())));

        doAnswer(call -> values.put(call.getArgument(0), call.getArgument(1)))
                .when(valueOps).set(anyString(), anyString(), any(Duration.class));
        lenient().when(valueOps.get(any())).thenAnswer(call -> values.get(call.<String>getArgument(0)));
        // 원소가 없는 Sorted Set은 실제 Redis처럼 없는 키로 본다
        lenient().when(template.hasKey(anyString())).thenAnswer(call -> {
            String key = call.getArgument(0);
            return values.containsKey(key) || hashes.containsKey(key)
                    || !zSets.getOrDefault(key, Map.of()).isEmpty();
        });
        lenient().when(template.delete(anyString())).thenAnswer(call ->
                deleteKey(call.getArgument(0), zSets, hashes, values));
        lenient().when(template.delete(anyCollection())).thenAnswer(call ->
                call.<Collection<String>>getArgument(0).stream()
                        .filter(key -> deleteKey(key, zSets, hashes, values))
                        .count());

        return template;
    }

    private static boolean deleteKey(String key, Map<?, ?>... stores) {
        boolean deleted = false;
        for (Map<?, ?> store : stores) {
            deleted |= store.remove(key) != null;
        }
        return deleted;
    }

    private static List<String> ascending(Map<String, Double> zSet) {
        if (zSet == null) {
            return new ArrayList<>();
        }
        List<Map.Entry<String, Double>> entries = new ArrayList<>(zSet.entrySet());
        entries.sort(Map.Entry.<String, Double>comparingByValue()
                .thenComparing(Map.Entry.comparingByKey(Comparator.naturalOrder())));
        List<String> members = new ArrayList<>();
        entries.forEach(entry -> members.add(entry.getKey()));
        return members;
    }

    /** 양끝을 포함하는 범위. 음수 인덱스는 뒤에서부터 센다(-1이 마지막). */
    private static Set<String> slice(List<String> members, long start, long end) {
        int size = members.size();
        int from = (int) Math.max(0, start < 0 ? size + start : start);
        int to = (int) Math.min(size, (end < 0 ? size + end : end) + 1);
        return from >= to ? new LinkedHashSet<>() : new LinkedHashSet<>(members.subList(from, to));
    }
}
