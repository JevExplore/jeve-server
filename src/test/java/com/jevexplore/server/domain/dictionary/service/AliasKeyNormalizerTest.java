package com.jevexplore.server.domain.dictionary.service;

import org.junit.jupiter.api.Test;

import java.text.Normalizer;

import static org.assertj.core.api.Assertions.assertThat;

class AliasKeyNormalizerTest {

    @Test
    void 유니코드_공백과_NBSP_탭_전각공백을_jev_lookup_key와_동일하게_정규화한다() {
        assertThat(AliasKeyNormalizer.normalize("\u00A0SKT\u00A0")).isEqualTo("skt");
        assertThat(AliasKeyNormalizer.normalize("\u3000SK\t\u00A0Telecom\u3000")).isEqualTo("sk telecom");
        assertThat(AliasKeyNormalizer.normalize("\u00A0\u3000\t  ")).isEmpty();

        String nfd = Normalizer.normalize("에스케이\u00A0텔레콤", Normalizer.Form.NFD);
        assertThat(AliasKeyNormalizer.normalize("\u00A0" + nfd + "\u3000")).isEqualTo("에스케이 텔레콤");

        assertThat(AliasKeyNormalizer.trimText("\u00A0SKT\u00A0")).isEqualTo("SKT");
        assertThat(AliasKeyNormalizer.trimText("\u3000SK Telecom\t\u00A0")).isEqualTo("SK Telecom");
        assertThat(AliasKeyNormalizer.trimText("\u00A0\u3000")).isEmpty();
    }
}
