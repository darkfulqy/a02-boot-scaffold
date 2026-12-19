import com.a02.boot.framework.core.utils.SpringUtils;
import com.a02.boot.framework.redis.utils.RedisUtils;
import org.redisson.Redisson;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.stream.IntStream;

public class SizeProbe {
    public static void main(String[] args) throws Exception {
        var config = new Config().setCodec(StringCodec.INSTANCE);
        config.useSingleServer()
                .setAddress("redis://127.0.0.1:" + Integer.parseInt(args[0]))
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(1).setPingConnectionInterval(0);
        var client = Redisson.create(config);
        try {
            var factory = new DefaultListableBeanFactory();
            factory.registerSingleton("redissonClient", client);
            new SpringUtils().postProcessBeanFactory(factory);
            int n = Integer.parseInt(args[1]);
            var rows = IntStream.range(0, n)
                    .mapToObj(i -> "x".repeat(56) + (10_000_000 + i)).toList();
            var map = new LinkedHashMap<String, String>();
            for (int i = 0; i < n; ++i) map.put("k" + (10_000_000 + i), rows.get(i));
            RedisUtils.setCacheList("probe:list", rows);
            RedisUtils.setCacheSet("probe:set", new LinkedHashSet<>(rows));
            RedisUtils.setCacheMap("probe:hash", map);

            var input = new BufferedReader(new InputStreamReader(System.in));
            System.out.println("READY");
            for (String op; (op = input.readLine()) != null;) {
                int value = switch (op) {
                    case "list-all" -> RedisUtils.getCacheList("probe:list").size();
                    case "list-count" -> RedisUtils.getCacheListSize("probe:list");
                    case "set-all" -> RedisUtils.getCacheSet("probe:set").size();
                    case "set-count" -> RedisUtils.getCacheSetSize("probe:set");
                    case "map-all" -> RedisUtils.getCacheMap("probe:hash").size();
                    case "map-count" -> RedisUtils.getCacheMapSize("probe:hash");
                    default -> throw new IllegalArgumentException(op);
                };
                if (value != n) throw new AssertionError(op + ": got " + value);
                System.out.println("RESULT " + op + " " + value);
            }
        } finally {
            client.shutdown();
        }
    }
}
