package com.jevexplore.server.domain.dictionary.service;

import com.jevexplore.server.domain.dictionary.dto.DictionaryAliasChangeResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryAliasRequest;
import com.jevexplore.server.domain.dictionary.dto.DictionaryType;
import com.jevexplore.server.domain.dictionary.repository.DictionaryEditRepository;
import com.jevexplore.server.domain.dictionary.repository.DictionaryEditRepository.CatalogState;
import com.jevexplore.server.domain.dictionary.repository.DictionaryEditRepository.LatestRule;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 관리자 별칭 사전 편집 서비스 (#127).
 * 별칭 추가·비활성화를 한 트랜잭션에서 처리하며 catalog.revision +1 및 ops.refresh_job(RULE_CHANGE)을 함께 기록함.
 */
@Service
@RequiredArgsConstructor
public class DictionaryEditService {

    private final DictionaryEditRepository repository;
    private final JsonMapper jsonMapper;

    @Transactional
    public DictionaryAliasChangeResponse addAlias(String actorId, DictionaryAliasRequest request) {
        ValidatedInput input = validate(request);

        if (!repository.masterExists(input.type(), input.code())) {
            throw new ApiException(ErrorStatus.DICTIONARY_MASTER_NOT_FOUND);
        }
        if (AliasKeyNormalizer.isNeverRegister(input.type(), input.aliasKey())) {
            throw new ApiException(ErrorStatus.DICTIONARY_ALIAS_CONFLICT);
        }

        repository.lockAliasKey(input.type(), input.aliasKey());
        List<LatestRule> existing = repository.findLatestRules(input.type(), input.aliasKey());

        for (LatestRule rule : existing) {
            if ("active".equals(rule.status())) {
                if (input.code().equals(rule.code())) {
                    throw new ApiException(ErrorStatus.DICTIONARY_ALIAS_ALREADY_EXISTS);
                }
                throw new ApiException(ErrorStatus.DICTIONARY_ALIAS_CONFLICT);
            }
            if ("blocked".equals(rule.status())) {
                throw new ApiException(ErrorStatus.DICTIONARY_ALIAS_CONFLICT);
            }
        }

        // 마스터 추가와 공유하는 catalog 잠금 안에서 최신 이름을 확인한다.
        boolean nameConflict = repository.findOtherMasterNames(input.type(), input.code()).stream()
                .map(AliasKeyNormalizer::normalize)
                .anyMatch(input.aliasKey()::equals);
        if (nameConflict) {
            throw new ApiException(ErrorStatus.DICTIONARY_ALIAS_CONFLICT);
        }

        String conditionsJson = buildConditions(actorId);
        UUID ruleId;
        long nextRevision;
        if (!existing.isEmpty()) {
            LatestRule inactive = existing.getFirst();
            ruleId = inactive.ruleId();
            nextRevision = inactive.revision() + 1;
        } else {
            ruleId = repository.createRule();
            nextRevision = 1L;
        }

        repository.insertRuleVersion(
                ruleId, nextRevision, input.type(), input.aliasKey(), input.aliasText(),
                input.code(), "active", conditionsJson
        );
        CatalogState catalog = repository.bumpCatalog();
        UUID refreshJobId = repository.insertRefreshJob(ruleId);

        return new DictionaryAliasChangeResponse(
                ruleId, nextRevision, input.type(), input.code(), input.aliasText(), input.aliasKey(),
                "active", catalog.revision(), catalog.dictionaryVersion(), refreshJobId, 1
        );
    }

    @Transactional
    public DictionaryAliasChangeResponse deactivateAlias(String actorId, DictionaryAliasRequest request) {
        ValidatedInput input = validate(request);

        repository.lockAliasKey(input.type(), input.aliasKey());
        List<LatestRule> activeForCode = repository.findLatestRules(input.type(), input.aliasKey()).stream()
                .filter(rule -> "active".equals(rule.status()) && input.code().equals(rule.code()))
                .toList();

        if (activeForCode.isEmpty()) {
            throw new ApiException(ErrorStatus.DICTIONARY_ALIAS_NOT_FOUND);
        }

        String conditionsJson = buildConditions(actorId);
        UUID primaryRuleId = null;
        long primaryRevision = 0L;
        String primaryAliasText = input.aliasText();
        UUID primaryRefreshJobId = null;

        for (LatestRule rule : activeForCode) {
            long nextRevision = rule.revision() + 1;
            String preservedText = StringUtils.hasText(rule.aliasText()) ? rule.aliasText() : input.aliasText();
            repository.insertRuleVersion(
                    rule.ruleId(), nextRevision, input.type(), input.aliasKey(), preservedText,
                    input.code(), "inactive", conditionsJson
            );
            UUID jobId = repository.insertRefreshJob(rule.ruleId());
            if (primaryRuleId == null) {
                primaryRuleId = rule.ruleId();
                primaryRevision = nextRevision;
                primaryAliasText = preservedText;
                primaryRefreshJobId = jobId;
            }
        }

        CatalogState catalog = repository.bumpCatalog();
        return new DictionaryAliasChangeResponse(
                primaryRuleId, primaryRevision, input.type(), input.code(), primaryAliasText, input.aliasKey(),
                "inactive", catalog.revision(), catalog.dictionaryVersion(), primaryRefreshJobId, activeForCode.size()
        );
    }

    private ValidatedInput validate(DictionaryAliasRequest request) {
        if (request == null
                || hasNul(request.type()) || hasNul(request.code()) || hasNul(request.alias())) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        String alias = request.alias();
        if (alias == null || !StandardCharsets.UTF_8.newEncoder().canEncode(alias)) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        DictionaryType type = DictionaryType.from(request.type().strip())
                .orElseThrow(() -> new ApiException(ErrorStatus.BAD_REQUEST));
        String code = request.code().strip();
        String aliasText = AliasKeyNormalizer.trimText(alias);
        String aliasKey = AliasKeyNormalizer.normalize(aliasText);
        if (code.isEmpty() || aliasKey.isEmpty()) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        return new ValidatedInput(type, code, aliasText, aliasKey);
    }

    private static boolean hasNul(String value) {
        return value != null && value.indexOf('\0') >= 0;
    }

    private String buildConditions(String actorId) {
        if (!StringUtils.hasText(actorId)) {
            return "{}";
        }
        return jsonMapper.writeValueAsString(Map.of("meta", Map.of("actor", actorId)));
    }

    private record ValidatedInput(DictionaryType type, String code, String aliasText, String aliasKey) {
    }
}
