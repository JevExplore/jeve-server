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

import java.nio.charset.StandardCharsets;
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

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private final MasterEditRepository repository;
    private final MasterQueryRepository queryRepository;
    private final DictionaryQueryService dictionaryQueryService;

    @Transactional
    public MasterCreateResponse create(String actorId, MasterCreateRequest request) {
        MasterSpec spec = MasterType.from(request.type().strip())
                .flatMap(MasterSpec::of)
                .orElseThrow(() -> new ApiException(ErrorStatus.BAD_REQUEST));
        MasterType type = spec.type();
        NewMaster master = validate(spec, request);

        // 번호 매기기와 이름 확인이 같은 종류의 다른 추가와 엇갈리지 않게 커밋까지 잠금
        repository.lockType(type);
        checkReferences(master.references());
        checkDuplicate(spec, master.names(), master.references().get(MasterType.CLIENT));

        // 9999를 넘으면 자릿수가 늘어남(P10000). 숫자는 로캘과 상관없이 ASCII로
        String code = spec.prefix() + String.format(Locale.ROOT, "%04d", repository.nextNumber(type, spec.prefix()));
        Map<String, Object> columns = new LinkedHashMap<>();
        columns.put(type.value() + "_id", code);
        columns.putAll(master.columns());
        String afterJson = repository.insert(type, columns);
        UUID changeId = repository.insertCreateLog(type, code, afterJson, parseUuid(actorId));
        log.info("마스터 추가 actor={} type={} code={}", actorId, type.value(), code);

        MasterEntryResponse entry = queryRepository.findEntry(type, code).orElseThrow();
        return new MasterCreateResponse(entry.type(), entry.code(), entry.name(), entry.category(), entry.aliasCount(), changeId);
    }

    /** MasterSpec 칸마다 필수·길이·날짜 확인. 글자는 NFC로 맞추고 앞뒤 공백(전각·NBSP 포함)을 뺀 뒤 저장 */
    private NewMaster validate(MasterSpec spec, MasterCreateRequest request) {
        Map<String, Object> columns = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        Map<MasterType, String> references = new LinkedHashMap<>();
        for (MasterSpec.Field field : spec.fields()) {
            String raw = field.value().apply(request);
            Object value = switch (field.kind()) {
                case DATE -> date(raw);
                case TEXT, CODE -> field.required() ? required(raw, field.maxLength()) : optional(raw, field.maxLength());
            };
            columns.put(field.column(), value);
            if (value instanceof String text && field.nameField()) {
                names.add(text);
            }
            if (value instanceof String code && field.reference() != null) {
                references.put(field.reference(), code);
            }
        }
        if (spec == MasterSpec.PROGRAM && !MasterSpec.PROGRAM_TYPES.contains(columns.get("type"))) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        // 계약 기간이 있는 종류(project)는 종료일이 시작일과 같거나 뒤
        if (columns.get("contract_start") instanceof LocalDate start && columns.get("contract_end") instanceof LocalDate end
                && end.isBefore(start)) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        return new NewMaster(columns, names, references);
    }

    private void checkReferences(Map<MasterType, String> references) {
        for (Map.Entry<MasterType, String> reference : references.entrySet()) {
            boolean exists = reference.getKey() == MasterType.PROGRAM && references.containsKey(MasterType.CLIENT)
                    ? repository.existsProgramForClient(reference.getValue(), references.get(MasterType.CLIENT))
                    : repository.exists(reference.getKey(), reference.getValue());
            if (!exists) {
                throw new ApiException(ErrorStatus.MASTER_REFERENCE_NOT_FOUND);
            }
        }
    }

    /**
     * 같은 종류 이름 칸과 같거나(대소문자·공백 무시), 같은 표기가 활성 별칭으로 있으면 409.
     * 비교는 별칭 사전 조회 키와 같은 정규화(AliasKeyNormalizer)로 함. 이름이 먼저, 그다음 별칭, 각각 코드 순으로 첫 번째를 알려 줌.
     * 사업 묶음은 고객사에 속해서 같은 고객사 안에서만 이름을 비교함 (다른 고객사의 같은 이름은 별개 사업)
     */
    private void checkDuplicate(MasterSpec spec, List<String> names, String clientId) {
        MasterType type = spec.type();
        Set<String> keys = names.stream().map(AliasKeyNormalizer::normalize).collect(Collectors.toSet());
        List<NamedMaster> existing = type == MasterType.PROGRAM
                ? repository.findNames(type, spec.displayColumn(), spec.nameColumns(), "client_id", clientId)
                : repository.findNames(type, spec.displayColumn(), spec.nameColumns(), null, null);
        for (NamedMaster master : existing) {
            if (master.fields().stream().map(AliasKeyNormalizer::normalize).anyMatch(keys::contains)) {
                throw conflict(type, master.code(), master.name(), "name");
            }
        }
        // rule_version은 client · tech · role · project 별칭만 허용한다.
        if (type == MasterType.PROGRAM) return;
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

    /** 비었거나 공백뿐이면 null. PostgreSQL text가 못 받는 NUL, UTF-8로 못 바꾸는 글자, 칸 길이를 넘으면 400 */
    private static String optional(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        if (value.indexOf('\0') >= 0) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        // NFC는 긴 입력에서 비싸서, 앞뒤 공백만 뺀 길이가 NFC로 줄어들 수 있는 폭(4배)보다 길면 정규화 전에 거절
        String trimmed = AliasKeyNormalizer.trimWhitespace(value);
        // 짝 없는 서로게이트(\uD800 등)는 JDBC가 UTF-8로 보낼 때 ?로 바뀌어서 중복 검사한 값과 저장된 값이 달라짐
        if (trimmed.codePointCount(0, trimmed.length()) > maxLength * 4
                || !StandardCharsets.UTF_8.newEncoder().canEncode(trimmed)) {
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
