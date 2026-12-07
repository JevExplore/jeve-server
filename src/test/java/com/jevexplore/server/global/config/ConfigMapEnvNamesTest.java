package com.jevexplore.server.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import java.util.List;
import java.util.Objects;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * k8s/configmap.yaml의 SPRING_DATASOURCE_HIKARI_* 환경변수 이름 확인 (#139).
 * SPRING_DATASOURCE_HIKARI_CONNECTION_TIMEOUT처럼 단어 사이에 밑줄을 쓰면 Spring이 HikariDataSource.getConnection()을
 * "connection.timeout" 속성의 부모(connection)로 보고, 설정을 묶는 도중 getConnection()을 불러 풀을 먼저 띄운다.
 * 그러면 그 뒤에 묶는 connection-init-sql이 "The configuration of the pool is sealed once started"로 실패해 dev Pod가 못 뜬다.
 * 로컬·CI에는 이 환경변수가 없어서 다른 테스트로는 못 잡는다 (SPRING_DATASOURCE_HIKARI_MAXIMUMPOOLSIZE처럼 밑줄 없이 쓴다)
 */
class ConfigMapEnvNamesTest {

    private static final String PREFIX = "data.SPRING_DATASOURCE_HIKARI_";

    @Test
    void Hikari_환경변수_이름에_단어_사이_밑줄이_없음() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("k8s/configmap.yaml"));
        Properties props = Objects.requireNonNull(yaml.getObject(), "k8s/configmap.yaml 파싱 결과가 비어 있음");

        List<String> keys = props.stringPropertyNames().stream()
                .filter(key -> key.startsWith(PREFIX))
                .sorted()
                .toList();

        assertThat(keys).as("configmap.yaml에 Hikari 환경변수가 있어야 함").isNotEmpty();
        assertThat(keys).allSatisfy(key ->
                assertThat(key.substring(PREFIX.length()))
                        .as("밑줄 없는 이름(MAXIMUMPOOLSIZE 등)으로 바꿔야 함: %s", key.substring("data.".length()))
                        .doesNotContain("_"));
    }
}
