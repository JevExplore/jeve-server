package com.jevexplore.server.domain.dictionary.service;

import com.jevexplore.server.domain.dictionary.dto.DictionaryEntryResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryListResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryType;
import com.jevexplore.server.domain.dictionary.repository.DictionaryQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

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
}
