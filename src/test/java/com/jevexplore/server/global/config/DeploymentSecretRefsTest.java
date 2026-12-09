package com.jevexplore.server.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

class DeploymentSecretRefsTest {

    private static final String CONTAINER = "spec.template.spec.containers[0]";
    private static final String SECRET_NAME = ".valueFrom.secretKeyRef.name";

    @Test
    void 서버는_허용된_Secret_키만_개별_주입한다() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("k8s/deployment.yaml"));
        Properties props = Objects.requireNonNull(yaml.getObject(), "k8s/deployment.yaml 파싱 결과가 비어 있음");

        assertThat(props.getProperty(CONTAINER + ".name")).isEqualTo("jeve-server");
        assertThat(props.stringPropertyNames())
                .noneMatch(key -> key.startsWith(CONTAINER + ".envFrom[") && key.contains(".secretRef"));

        Map<String, String> secretRefs = new HashMap<>();
        Set<String> optionalRefs = new HashSet<>();
        for (String key : props.stringPropertyNames()) {
            if (!key.startsWith(CONTAINER + ".env[") || !key.endsWith(SECRET_NAME)) {
                continue;
            }
            String env = key.substring(0, key.length() - SECRET_NAME.length());
            String name = props.getProperty(env + ".name");
            String secret = props.getProperty(key);
            String secretKey = props.getProperty(env + ".valueFrom.secretKeyRef.key");
            assertThat(secretRefs.put(name, secret + "/" + secretKey))
                    .as("같은 환경변수에 Secret 키가 중복 지정됨: %s", name)
                    .isNull();
            if (Boolean.parseBoolean(props.getProperty(env + ".valueFrom.secretKeyRef.optional"))) {
                optionalRefs.add(name);
            }
        }

        assertThat(secretRefs).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
                entry("DB_URL", "rds-credentials/SPRING_DATASOURCE_URL"),
                entry("DB_USERNAME", "rds-credentials/PGUSER"),
                entry("DB_PASSWORD", "rds-credentials/PGPASSWORD"),
                entry("JWT_SECRET", "app-secrets/JWT_SECRET"),
                entry("INTERNAL_API_TOKEN", "app-secrets/INTERNAL_API_TOKEN"),
                entry("REDIS_HOST", "app-secrets/REDIS_HOST"),
                entry("REDIS_PORT", "app-secrets/REDIS_PORT"),
                entry("REDIS_PASSWORD", "app-secrets/REDIS_PASSWORD"),
                entry("SEARCH_HISTORY_REDIS_PASSWORD", "jeve-search-history-redis/password"),
                entry("BOOTSTRAP_ADMIN_LOGIN_ID", "jeve-server-bootstrap-admin/login-id"),
                entry("BOOTSTRAP_ADMIN_PASSWORD", "jeve-server-bootstrap-admin/password")
        ));
        assertThat(optionalRefs).containsExactlyInAnyOrder(
                "BOOTSTRAP_ADMIN_LOGIN_ID", "BOOTSTRAP_ADMIN_PASSWORD");
    }
}
