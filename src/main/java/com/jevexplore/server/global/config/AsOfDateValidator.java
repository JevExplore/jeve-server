package com.jevexplore.server.global.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 기준일 app.as-of(APP_AS_OF) 형식 확인 (#139). 값은 Hikari connection-init-sql로 DB 접속 설정값 jeve.as_of가 되고
 * V9 work.as_of_date()가 date로 읽음. 형식이 틀리면 트리거가 있는 쓰기가 전부 실패하니 DataSource를 만들기 전에 막음.
 * BeanFactoryPostProcessor라 다른 빈(DataSource, Flyway)보다 먼저 돎
 */
@Component
public class AsOfDateValidator implements BeanFactoryPostProcessor, EnvironmentAware {

    static final String PROPERTY = "app.as-of";
    private static final Pattern BASIC = Pattern.compile("[0-9]{8}");
    private static final Pattern ISO = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        LocalDate date = parse(environment.getProperty(PROPERTY, ""));
        // 공백만 들어오거나 앞뒤 공백이 있는 값을 표준 형식("" 또는 YYYY-MM-DD)으로 덮어써 Hikari init-sql이 안전하게 전달하게 함
        if (environment instanceof ConfigurableEnvironment configurable) {
            configurable.getPropertySources().addFirst(new MapPropertySource(
                    "validatedAsOfDate", Map.of(PROPERTY, date == null ? "" : date.toString())));
        }
    }

    /** 비면 null(오늘). YYYYMMDD(jeve-jev JEVE_AS_OF 형식) 또는 YYYY-MM-DD, 그 밖은 시작 실패 */
    static LocalDate parse(String value) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty()) {
            return null;
        }
        try {
            LocalDate parsed = null;
            if (BASIC.matcher(text).matches()) {
                parsed = LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
            } else if (ISO.matcher(text).matches()) {
                parsed = LocalDate.parse(text);
            }
            if (parsed != null) {
                if (parsed.getYear() < 1) {
                    throw new IllegalStateException(PROPERTY + "(APP_AS_OF)의 연도는 0001 이상이어야 합니다");
                }
                return parsed;
            }
        } catch (DateTimeParseException e) {
            // 아래에서 같은 메시지로 실패
        }
        throw new IllegalStateException(PROPERTY + "(APP_AS_OF)는 YYYYMMDD 또는 YYYY-MM-DD여야 합니다");
    }
}
