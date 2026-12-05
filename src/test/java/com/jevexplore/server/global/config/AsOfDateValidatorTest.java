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
        for (String value : new String[]{"2026/12/01", "20261301", "2026-02-30", "x';DROP", "202612011"}) {
            assertThatThrownBy(() -> AsOfDateValidator.parse(value)).isInstanceOf(IllegalStateException.class);
        }
    }
}
