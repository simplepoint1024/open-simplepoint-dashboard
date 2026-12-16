package org.simplepoint.cache.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisJsonCacheServiceTest {

  @Test
  @SuppressWarnings("unchecked")
  void multipleGetAsMapSupportsNonListCollectionsAndPreservesKeyAlignmentOnCacheMiss() {
    ValueOperations<String, String> ops =
        (ValueOperations<String, String>)
            Proxy.newProxyInstance(
                ValueOperations.class.getClassLoader(),
                new Class<?>[] {ValueOperations.class},
                (proxy, method, args) -> {
                  if ("multiGet".equals(method.getName())) {
                    return Arrays.asList(null, "\"second\"", "\"third\"");
                  }
                  throw new UnsupportedOperationException(method.getName());
                });
    RedisTemplate<String, String> template =
        new RedisTemplate<>() {
          @Override
          public ValueOperations<String, String> opsForValue() {
            return ops;
          }
        };

    final RedisJsonCacheService service = new RedisJsonCacheService(new ObjectMapper(), template);
    Set<String> keys = new LinkedHashSet<>(Arrays.asList("k1", "k2", "k3"));

    Map<String, String> result = service.multipleGetAsMap(keys, String.class);

    assertEquals(Map.of("k2", "second", "k3", "third"), result);
    assertFalse(result.containsKey("k1"));
  }
}
