package org.simplepoint.data.jpa.base;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** Ensures JPA repository interfaces never let API default stubs shadow BaseRepositoryImpl. */
class BaseRepositoryContractTest {

  @Test
  void allApiDefaultMethodsAreRedeclaredAbstractOnJpaBaseRepository() throws NoSuchMethodException {
    var apiDefaults =
        Arrays.stream(org.simplepoint.api.base.BaseRepository.class.getDeclaredMethods())
            .filter(Method::isDefault)
            .toList();
    assertThat(apiDefaults).isNotEmpty();
    for (Method apiMethod : apiDefaults) {
      Method jpaMethod =
          BaseRepository.class.getDeclaredMethod(
              apiMethod.getName(), apiMethod.getParameterTypes());
      assertThat(Modifier.isAbstract(jpaMethod.getModifiers()))
          .as("JPA BaseRepository must redeclare %s as abstract", apiMethod.getName())
          .isTrue();
      assertThat(jpaMethod.isDefault())
          .as("JPA BaseRepository must not keep %s as default", apiMethod.getName())
          .isFalse();
    }
  }
}
