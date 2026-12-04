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
    /**
     * 앞뒤 공백. 뒤쪽은 공백 구간 시작에서만 끝까지 보게 (?<!\\s)를 붙임.
     * \\s+$만 쓰면 중간의 긴 공백 구간에서 위치마다 끝까지 다시 훑어서 공백 5만 개에 몇 초가 걸림
     */
    private static final Pattern EDGE_UNICODE_WHITESPACE =
            Pattern.compile("\\A\\s+|(?<!\\s)\\s+\\z", Pattern.UNICODE_CHARACTER_CLASS);

    private static final Map<DictionaryType, Set<String>> NEVER_REGISTER = Map.of(
            DictionaryType.ROLE, Set.of("팀장", "architect", "사업관리"),
            DictionaryType.TECH, Set.of("사업관리", "품질관리", "이슈관리")
    );

    private AliasKeyNormalizer() {
    }

    /** 원래 표기(alias_text)용: NFC 정규화 후 앞뒤 유니코드 공백(NBSP·전각 공백 포함) 제거 */
    public static String trimText(String text) {
        if (text == null) {
            return "";
        }
        String nfc = Normalizer.normalize(text, Normalizer.Form.NFC);
        return EDGE_UNICODE_WHITESPACE.matcher(nfc).replaceAll("");
    }

    /** NFC 없이 앞뒤 유니코드 공백만 제거 (정규화 전에 길이를 먼저 볼 때) */
    public static String trimWhitespace(String text) {
        return text == null ? "" : EDGE_UNICODE_WHITESPACE.matcher(text).replaceAll("");
    }

    /** 조회 키(alias_key)용: NFC -> 유니코드 공백을 단일 ASCII 공백으로 -> 앞뒤 제거 -> 소문자 */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String nfc = Normalizer.normalize(text, Normalizer.Form.NFC);
        return UNICODE_WHITESPACE.matcher(nfc).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }

    public static boolean isNeverRegister(DictionaryType type, String aliasKey) {
        return NEVER_REGISTER.getOrDefault(type, Set.of()).contains(aliasKey);
    }
}
