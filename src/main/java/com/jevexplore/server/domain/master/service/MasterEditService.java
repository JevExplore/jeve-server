package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.dictionary.service.AliasKeyNormalizer;
import com.jevexplore.server.domain.dictionary.service.DictionaryQueryService;
import com.jevexplore.server.domain.master.dto.MasterConflictResponse;
import com.jevexplore.server.domain.master.dto.MasterCreateRequest;
import com.jevexplore.server.domain.master.dto.MasterCreateResponse;
import com.jevexplore.server.domain.master.dto.MasterEntryResponse;
import com.jevexplore.server.domain.master.dto.MasterType;
import com.jevexplore.server.domain.master.repository.MasterEditRepository;
import com.jevexplore.server.domain.master.repository.MasterEditRepository.NamedMaster;
import com.jevexplore.server.domain.master.repository.MasterQueryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 관리자 마스터 추가 (#150). 요청·승인 단계 없이 바로 반영하고 같은 트랜잭션에서 master.change_log(applied, create)를 남김.
 * 코드는 종류별 다음 번호(P1065 등)를 서버가 매기고, 이름 칸이나 활성 별칭이 겹치면 409 MASTER4091로 막음
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MasterEditService {

    /** 추가할 수 있는 종류와 코드 머리글자. domain · program은 나중에 */
    private static final Map<MasterType, String> PREFIX = Map.of(
            MasterType.CLIENT, "C",
            MasterType.PROJECT, "P",
            MasterType.TECH, "S",
            MasterType.ROLE, "R"
    );

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private final MasterEditRepository repository;
    private final MasterQueryRepository queryRepository;
    private final DictionaryQueryService dictionaryQueryService;

    @Transactional
    public MasterCreateResponse create(String actorId, MasterCreateRequest request) {
        MasterType type = MasterType.from(request.type().strip())
                .filter(PREFIX::containsKey)
                .orElseThrow(() -> new ApiException(ErrorStatus.BAD_REQUEST));
        NewMaster master = validate(type, request);

        // 번호 매기기와 이름 확인이 같은 종류의 다른 추가와 엇갈리지 않게 커밋까지 잠금
        repository.lockType(type);
        checkReferences(master.references());
        checkDuplicate(type, master.names());

        String prefix = PREFIX.get(type);
        // 9999를 넘으면 자릿수가 늘어남(P10000). 숫자는 로캘과 상관없이 ASCII로
        String code = prefix + String.format(Locale.ROOT, "%04d", repository.nextNumber(type, prefix));
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put(idColumn(type), code);
        columns.putAll(master.columns());
        String afterJson = repository.insert(type, columns);
        UUID changeId = repository.insertCreateLog(type, code, afterJson, parseUuid(actorId));
        log.info("마스터 추가 actor={} type={} code={}", actorId, type.value(), code);

        MasterEntryResponse entry = queryRepository.findEntry(type, code).orElseThrow();
        return new MasterCreateResponse(entry.type(), entry.code(), entry.name(), entry.category(), entry.aliasCount(), changeId);
    }

    /** 종류별 필수 칸과 길이. 글자는 NFC로 맞추고 앞뒤 공백(전각·NBSP 포함)을 뺀 뒤 저장 */
    private NewMaster validate(MasterType type, MasterCreateRequest request) {
        Map<String, Object> columns = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        Map<MasterType, String> references = new LinkedHashMap<>();
        switch (type) {
            case PROJECT -> {
                String name = required(request.name(), 300);
                String clientId = required(request.clientId(), 10);
                String domainId = required(request.domainId(), 10);
                String programId = optional(request.programId(), 10);
                LocalDate start = date(request.contractStart());
                LocalDate end = date(request.contractEnd());
                if (end.isBefore(start)) {
                    throw new ApiException(ErrorStatus.BAD_REQUEST);
                }
                columns.put("name", name);
                columns.put("client_id", clientId);
                columns.put("domain_id", domainId);
                columns.put("program_id", programId);
                columns.put("contract_start", start);
                columns.put("contract_end", end);
                names.add(name);
                references.put(MasterType.CLIENT, clientId);
                references.put(MasterType.DOMAIN, domainId);
                if (programId != null) {
                    references.put(MasterType.PROGRAM, programId);
                }
            }
            case CLIENT -> {
                String name = required(request.name(), 200);
                String displayName = required(request.displayName(), 200);
                String domainId = required(request.domainId(), 10);
                columns.put("name", name);
                columns.put("display_name", displayName);
                // 정규화 서버가 약어로도 고객사를 찾아서(jeve-jev rds_resources) 이름 칸과 같이 중복을 봄
                String abbr = optional(request.abbr(), 30);
                columns.put("abbr", abbr);
                columns.put("domain_id", domainId);
                names.add(name);
                names.add(displayName);
                if (abbr != null) {
                    names.add(abbr);
                }
                references.put(MasterType.DOMAIN, domainId);
            }
            case TECH -> {
                String name = required(request.name(), 100);
                columns.put("name", name);
                columns.put("category", required(request.category(), 100));
                names.add(name);
            }
            case ROLE -> {
                String name = required(request.name(), 50);
                String fullName = optional(request.fullName(), 100);
                String koName = optional(request.koName(), 100);
                columns.put("name", name);
                columns.put("role_group", required(request.roleGroup(), 10));
                columns.put("full_name", fullName);
                columns.put("ko_name", koName);
                names.add(name);
                if (fullName != null) {
                    names.add(fullName);
                }
                if (koName != null) {
                    names.add(koName);
                }
            }
            default -> throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        return new NewMaster(columns, names, references);
    }

    private void checkReferences(Map<MasterType, String> references) {
        for (Map.Entry<MasterType, String> reference : references.entrySet()) {
            if (!repository.exists(reference.getKey(), reference.getValue())) {
                throw new ApiException(ErrorStatus.MASTER_REFERENCE_NOT_FOUND);
            }
        }
    }

    /**
     * 같은 종류 이름 칸과 같거나(대소문자·공백 무시), 같은 표기가 활성 별칭으로 있으면 409.
     * 비교는 별칭 사전 조회 키와 같은 정규화(AliasKeyNormalizer)로 함. 이름이 먼저, 그다음 별칭, 각각 코드 순으로 첫 번째를 알려 줌
     */
    private void checkDuplicate(MasterType type, List<String> names) {
        Set<String> keys = names.stream().map(AliasKeyNormalizer::normalize).collect(Collectors.toSet());
        List<NamedMaster> existing = repository.findNames(type);
        for (NamedMaster master : existing) {
            if (master.fields().stream().map(AliasKeyNormalizer::normalize).anyMatch(keys::contains)) {
                throw conflict(type, master.code(), master.name(), "name");
            }
        }
        String code = dictionaryQueryService.findActiveAliasCode(type.value(), names).orElse(null);
        if (code != null) {
            String name = existing.stream().filter(master -> master.code().equals(code))
                    .map(NamedMaster::name).findFirst().orElse(null);
            throw conflict(type, code, name, "alias");
        }
    }

    private static ApiException conflict(MasterType type, String code, String name, String matchedBy) {
        return new ApiException(ErrorStatus.MASTER_DUPLICATED, new MasterConflictResponse(type, code, name, matchedBy));
    }

    private static String required(String value, int maxLength) {
        String text = optional(value, maxLength);
        if (text == null) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        return text;
    }

    /** 비었거나 공백뿐이면 null. PostgreSQL text가 못 받는 NUL이나 칸 길이를 넘으면 400 */
    private static String optional(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        if (value.indexOf('\0') >= 0) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        // NFC는 긴 입력에서 비싸서, 앞뒤 공백만 뺀 길이가 NFC로 줄어들 수 있는 폭(4배)보다 길면 정규화 전에 거절
        String trimmed = AliasKeyNormalizer.trimWhitespace(value);
        if (trimmed.codePointCount(0, trimmed.length()) > maxLength * 4) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        String text = AliasKeyNormalizer.trimText(trimmed);
        // varchar(n)은 글자 수라 UTF-16 길이 말고 코드 포인트 수로 (이모지 하나가 2로 세지지 않게)
        if (text.codePointCount(0, text.length()) > maxLength) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        return text.isEmpty() ? null : text;
    }

    /**
     * YYYY-MM-DD. 없거나 형식이 틀리면 400.
     * LocalDate.parse는 +6000000-01-01 같은 확장 연도도 받아서 PostgreSQL date 범위를 넘으면 500이 되니 네 자리 연도(0001~)만
     */
    private static LocalDate date(String value) {
        String text = value == null ? "" : value.strip();
        if (!DATE.matcher(text).matches() || text.startsWith("0000-")) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
    }

    private static String idColumn(MasterType type) {
        return type.value() + "_id";
    }

    /** 토큰 subject는 계정 userId(UUID). 아니면 처리자 없이 남김 */
    private static UUID parseUuid(String actorId) {
        try {
            return actorId == null ? null : UUID.fromString(actorId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private record NewMaster(Map<String, Object> columns, List<String> names, Map<MasterType, String> references) {
    }
}
