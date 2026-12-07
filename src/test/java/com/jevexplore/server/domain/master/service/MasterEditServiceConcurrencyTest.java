package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.master.dto.MasterCreateRequest;
import com.jevexplore.server.domain.master.dto.MasterCreateResponse;
import com.jevexplore.server.global.exception.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 마스터 추가를 동시에 보내도 번호·이름이 겹치지 않는지 (#150).
 * 각 요청이 자기 트랜잭션으로 커밋해야 해서 @Transactional 없이 돌리고 끝나면 넣은 행을 지움
 */
@SpringBootTest
class MasterEditServiceConcurrencyTest {

    private static final String NAME_PREFIX = "ZMC 동시 ";

    @Autowired
    private MasterEditService masterEditService;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("""
                DELETE FROM master.change_log
                 WHERE entity = 'tech' AND entity_key IN (SELECT tech_id FROM master.tech WHERE name LIKE ?)
                """, NAME_PREFIX + "%");
        jdbc.update("DELETE FROM master.tech WHERE name LIKE ?", NAME_PREFIX + "%");
    }

    @Test
    void 동시에_추가해도_코드가_겹치지_않고_같은_이름은_하나만_들어간다() throws Exception {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            names.add(NAME_PREFIX + i);
        }
        names.add(NAME_PREFIX + "같은 이름");
        names.add(NAME_PREFIX + "같은 이름");

        ExecutorService pool = Executors.newFixedThreadPool(names.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MasterCreateResponse>> results = new ArrayList<>();
        try {
            for (String name : names) {
                results.add(pool.submit(() -> {
                    start.await();
                    return masterEditService.create(UUID.randomUUID().toString(), new MasterCreateRequest(
                            "tech", name, null, null, null, null, null, null, null, "ZMC 분류", null, null, null));
                }));
            }
            start.countDown();

            List<String> codes = new ArrayList<>();
            int conflicts = 0;
            for (Future<MasterCreateResponse> result : results) {
                try {
                    codes.add(result.get(30, TimeUnit.SECONDS).code());
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(ApiException.class);
                    conflicts++;
                }
            }
            assertThat(conflicts).isEqualTo(1);
            assertThat(codes).hasSize(7).doesNotHaveDuplicates();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM master.tech WHERE name LIKE ?", Integer.class,
                    NAME_PREFIX + "%")).isEqualTo(7);
        } finally {
            pool.shutdownNow();
        }
    }
}
