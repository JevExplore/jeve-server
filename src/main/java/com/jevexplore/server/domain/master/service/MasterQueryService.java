package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.master.dto.ClientOptionListResponse;
import com.jevexplore.server.domain.master.dto.MasterEntryResponse;
import com.jevexplore.server.domain.master.dto.MasterListResponse;
import com.jevexplore.server.domain.master.dto.MasterType;
import com.jevexplore.server.domain.master.repository.MasterQueryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MasterQueryService {

    private final MasterQueryRepository repository;

    /**
     * query는 앞뒤 공백을 빼고, 비면 전체.
     * 개수와 목록을 같은 스냅샷에서 읽게 REPEATABLE_READ (READ COMMITTED면 그사이 적재·삭제로 total과 entries가 어긋남)
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MasterListResponse list(MasterType type, String query, int page, int size) {
        String keyword = query == null || query.isBlank() ? null : query.strip();
        Map<String, Long> counts = repository.countByType(keyword);
        long total = type == null
                ? counts.values().stream().mapToLong(Long::longValue).sum()
                : counts.getOrDefault(type.value(), 0L);
        // int 곱셈은 큰 page에서 음수로 넘어가서 long. 개수를 넘는 페이지면 목록 쿼리 없이 빈 배열
        long offset = (long) page * size;
        List<MasterEntryResponse> entries = offset >= total ? List.of() : repository.find(type, keyword, offset, size);
        return new MasterListResponse(entries, total, counts, page, size);
    }

    /** 검색 화면 고객사 필터 목록 (#88) */
    @Transactional(readOnly = true)
    public ClientOptionListResponse clientOptions() {
        return new ClientOptionListResponse(repository.findClientOptions());
    }
}
