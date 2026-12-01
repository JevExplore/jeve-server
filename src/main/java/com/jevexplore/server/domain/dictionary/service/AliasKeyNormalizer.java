package com.jevexplore.server.domain.dictionary.service;

import com.jevexplore.server.domain.dictionary.dto.DictionaryType;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * jeve-jev(jev_loop/data.py lookup_key)와 동일한 별칭 조회 키 정규화 규칙:
 * Unicode NFC -> 앞뒤 공백 제거 -> 연속 공백 단일 공백 축소 -> 소문자.
 * NEVER_REGISTER 역시 jeve-jev(jev_loop/growth.py)와 동일하게 유지.
 */
public final class AliasKeyNormalizer {

    private static final Pattern UNICODE_WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    private static final Map<DictionaryType, Set<String>> NEVER_REGISTER = Map.of(
            DictionaryType.ROLE, Set.of("팀장", "architect", "사업관리"),
            DictionaryType.TECH, Set.of("사업관리", "품질관리", "이슈관리")
    );

    private AliasKeyNormalizer() {
    }

    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String nfc = Normalizer.normalize(text, Normalizer.Form.NFC).strip();
        return UNICODE_WHITESPACE.matcher(nfc).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    public static boolean isNeverRegister(DictionaryType type, String aliasKey) {
        return NEVER_REGISTER.getOrDefault(type, Set.of()).contains(aliasKey);
    }
}
