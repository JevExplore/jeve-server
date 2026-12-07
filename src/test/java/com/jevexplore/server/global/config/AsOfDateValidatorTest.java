package com.jevexplore.server.global.config;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AsOfDateValidatorTest {

    @Test
    void 비면_오늘이라_null() {
        assertThat(AsOfDateValidator.parse("")).isNull();
        assertThat(AsOfDateValidator.parse("  ")).isNull();
        assertThat(AsOfDateValidator.parse(null)).isNull();
    }

    @Test
    void jev_형식과_ISO_형식을_받음() {
        assertThat(AsOfDateValidator.parse("20261201")).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(AsOfDateValidator.parse(" 2026-12-01 ")).isEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    void 틀린_형식이나_없는_날짜는_시작_실패() {
        for (String value : new String[]{"2026/12/01", "20261301", "2026-02-30", "0000-01-01", "00000101", "x';DROP", "202612011"}) {
            assertThatThrownBy(() -> AsOfDateValidator.parse(value)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void 검증_뒤_공백이나_8자리_날짜를_표준_형식으로_정규화() {
        var blankEnv = new org.springframework.mock.env.MockEnvironment().withProperty(AsOfDateValidator.PROPERTY, "   ");
        var v1 = new AsOfDateValidator();
        v1.setEnvironment(blankEnv);
        v1.postProcessBeanFactory(null);
        assertThat(blankEnv.getProperty(AsOfDateValidator.PROPERTY)).isEqualTo("");

        var dateEnv = new org.springframework.mock.env.MockEnvironment().withProperty(AsOfDateValidator.PROPERTY, " 20261201 ");
        var v2 = new AsOfDateValidator();
        v2.setEnvironment(dateEnv);
        v2.postProcessBeanFactory(null);
        assertThat(dateEnv.getProperty(AsOfDateValidator.PROPERTY)).isEqualTo("2026-12-01");
    }
}
