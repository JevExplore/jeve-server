package com.jevexplore.server.domain.dictionary.dto;

/** 활성 별칭 하나가 가리키는 마스터 코드 (새 마스터 중복 확인용, #150) */
public record DictionaryAliasOwner(String aliasKey, String code) {
}
