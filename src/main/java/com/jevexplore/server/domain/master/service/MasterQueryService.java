package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.master.dto.MasterListResponse;
import com.jevexplore.server.domain.master.dto.MasterType;
import com.jevexplore.server.domain.master.repository.MasterQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class MasterQueryService {

    private final MasterQueryRepository repository;

    /** query는 앞뒤 공백을 빼고, 비면 전체. 같은 트랜잭션에서 읽어서 목록과 개수가 같은 시점 */
    @Transactional(readOnly = true)
    public MasterListResponse list(MasterType type, String query, int page, int size) {
        String keyword = query == null || query.isBlank() ? null : query.strip();
        Map<String, Long> counts = repository.countByType(keyword);
        long total = type == null
                ? counts.values().stream().mapToLong(Long::longValue).sum()
                : counts.getOrDefault(type.value(), 0L);
        return new MasterListResponse(repository.find(type, keyword, page * size, size), total, counts, page, size);
    }
}
