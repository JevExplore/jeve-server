package com.jevexplore.server.domain.dictionary.service;

import com.jevexplore.server.domain.dictionary.dto.DictionaryEntryResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryListResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryType;
import com.jevexplore.server.domain.dictionary.repository.DictionaryQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class DictionaryQueryService {

    private final DictionaryQueryRepository repository;

    /**
     * query는 앞뒤 공백을 빼고, 비면 전체.
     * 버전·개수·목록을 같은 스냅샷에서 읽게 REPEATABLE_READ (마스터 조회와 같은 이유)
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DictionaryListResponse list(DictionaryType type, String query, int page, int size) {
        String keyword = query == null || query.isBlank() ? null : query.strip();
        Map<String, Long> counts = repository.countByType(keyword);
        long total = type == null
                ? counts.values().stream().mapToLong(Long::longValue).sum()
                : counts.getOrDefault(type.value(), 0L);
        // int 곱셈은 큰 page에서 음수로 넘어가서 long. 개수를 넘는 페이지면 목록 쿼리 없이 빈 배열
        long offset = (long) page * size;
        List<DictionaryEntryResponse> entries = offset >= total ? List.of() : repository.find(type, keyword, offset, size);
        return new DictionaryListResponse(repository.findVersion(), entries, total, counts, page, size);
    }

    /**
     * 표기들을 사전 조회 키로 바꿔서 활성 별칭이 가리키는 코드(코드 순 첫 번째)를 찾음 (새 마스터 중복 확인, #150).
     * 부르는 쪽 트랜잭션에 그대로 참여하고, 사전 쓰기 잠금(dict:catalog)을 공유로 잡아 그 트랜잭션이 끝날 때까지 사전 쓰기를 기다리게 함
     */
    public Optional<String> findActiveAliasCode(String entityType, Collection<String> texts) {
        List<String> keys = texts.stream().map(AliasKeyNormalizer::normalize).filter(key -> !key.isEmpty()).distinct().toList();
        return repository.findActiveAliasCode(entityType, keys);
    }
}
