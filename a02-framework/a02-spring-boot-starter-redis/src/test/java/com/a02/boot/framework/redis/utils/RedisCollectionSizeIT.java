package com.a02.boot.framework.redis.utils;

import com.a02.boot.framework.core.utils.SpringUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用独立测试 Redis，并在单独的 JVM 中运行，隔离 RedisUtils 的静态客户端。
 * <pre>
 * mvn -pl :a02-spring-boot-starter-redis -am -Dtest=RedisCollectionSizeIT
 *     -Dsurefire.failIfNoSpecifiedTests=false -Da02.test.redisPort=6379 test
 * </pre>
 */
@EnabledIfSystemProperty(named = "a02.test.redisPort", matches = "[0-9]+")
class RedisCollectionSizeIT {

    private static RedissonClient client;
    private final String key = "a02:size:" + UUID.randomUUID();

    @BeforeAll
    static void registerClient() {
        var config = new Config();
        config.useSingleServer().setAddress("redis://127.0.0.1:" + System.getProperty("a02.test.redisPort"));
        client = Redisson.create(config);

        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("redissonClient", client);
        new SpringUtils().postProcessBeanFactory(beans);
    }

    @AfterEach
    void removeTestKey() {
        client.getKeys().delete(key);
    }

    @AfterAll
    static void closeClient() {
        if (client != null) {
            client.shutdown();
        }
    }

    @Test
    void missingKeyReturnsZeroWithoutCreatingACollection() {
        assertEquals(0, RedisUtils.getCacheListSize(key));
        assertEquals(0, RedisUtils.getCacheSetSize(key));
        assertEquals(0, RedisUtils.getCacheMapSize(key));
        assertFalse(RedisUtils.isExistsObject(key));
    }

    @Test
    void listCountsDuplicateEntries() {
        var entries = List.of("a", "a", "b");
        RedisUtils.setCacheList(key, entries);
        assertTrue(RedisUtils.expire(key, Duration.ofMinutes(1)));

        assertEquals(3, RedisUtils.getCacheListSize(key));
        assertEquals(entries, RedisUtils.getCacheList(key));
        assertTrue(RedisUtils.getTimeToLive(key) > 0);
    }

    @Test
    void setCountsDistinctMembers() {
        var members = Set.of("a", "b");
        RedisUtils.setCacheSet(key, members);
        RedisUtils.addCacheSet(key, "a");
        assertTrue(RedisUtils.expire(key, Duration.ofMinutes(1)));

        assertEquals(2, RedisUtils.getCacheSetSize(key));
        assertEquals(members, RedisUtils.getCacheSet(key));
        assertTrue(RedisUtils.getTimeToLive(key) > 0);
    }

    @Test
    void overwritingAFieldDoesNotIncreaseMapSize() {
        RedisUtils.setCacheMap(key, Map.of("id", "old"));
        RedisUtils.setCacheMapValue(key, "id", "new");
        assertTrue(RedisUtils.expire(key, Duration.ofMinutes(1)));

        assertEquals(1, RedisUtils.getCacheMapSize(key));
        assertEquals(Map.of("id", "new"), RedisUtils.getCacheMap(key));
        assertTrue(RedisUtils.getTimeToLive(key) > 0);
    }
}
