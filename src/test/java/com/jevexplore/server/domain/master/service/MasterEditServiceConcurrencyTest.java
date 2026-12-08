package com.jevexplore.server.domain.master.service;

import com.jevexplore.server.domain.dictionary.dto.DictionaryAliasRequest;
import com.jevexplore.server.domain.dictionary.service.DictionaryEditService;
import com.jevexplore.server.domain.master.dto.MasterCreateRequest;
import com.jevexplore.server.domain.master.dto.MasterCreateResponse;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Autowired
    private DictionaryEditService dictionaryEditService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void 별칭과_마스터_추가를_겹쳐_실행하면_먼저_커밋한_한쪽만_성공한다() throws Exception {
        String actor = UUID.randomUUID().toString();
        String existingCode = "SZMC1";
        var catalogBefore = jdbc.queryForList("""
                SELECT revision, updated_at FROM dictionary.catalog WHERE catalog_id = 1
                """);
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES (?, 'ZMC 별칭 대상', '분류')", existingCode);
        var transaction = new TransactionTemplate(transactionManager);
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            for (boolean masterFirst : List.of(true, false)) {
                String name = NAME_PREFIX + (masterFirst ? "마스터 먼저" : "별칭 먼저");
                Runnable master = () -> masterEditService.create(actor,
                        new MasterCreateRequest("tech", name, null, null, null, null, null, null, null, "분류", null));
                Runnable alias = () -> dictionaryEditService.addAlias(actor,
                        new DictionaryAliasRequest("tech", existingCode, name));
                Future<?> loser = transaction.execute(status -> {
                    (masterFirst ? master : alias).run();
                    var waitingPid = new CompletableFuture<Integer>();
                    Future<?> pending = pool.submit(() -> transaction.executeWithoutResult(ignored -> {
                        waitingPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        (masterFirst ? alias : master).run();
                    }));
                    assertThat(waitingOnCatalogLock(waitingPid, pending))
                            .as("두 번째 요청이 첫 번째 트랜잭션의 advisory lock을 기다림")
                            .isTrue();
                    return pending;
                });
                assertThatThrownBy(() -> loser.get(10, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class)
                        .cause().isInstanceOfSatisfying(ApiException.class, error ->
                                assertThat(error.getErrorStatus()).isEqualTo(masterFirst
                                        ? ErrorStatus.DICTIONARY_ALIAS_CONFLICT : ErrorStatus.MASTER_DUPLICATED));
            }
        } finally {
            transaction.executeWithoutResult(status -> {
                jdbc.query("SELECT pg_advisory_xact_lock(hashtext('dict:catalog'))", (rs, row) -> null);
                jdbc.update("""
                        DELETE FROM ops.refresh_job WHERE rule_id IN
                        (SELECT rule_id FROM dictionary.rule_version WHERE tech_id = ?)
                        """, existingCode);
                List<UUID> createdRules = jdbc.query("""
                        DELETE FROM dictionary.rule_version WHERE tech_id = ? RETURNING rule_id
                        """, (rs, i) -> rs.getObject(1, UUID.class), existingCode);
                createdRules.forEach(id -> jdbc.update("DELETE FROM dictionary.rule WHERE rule_id = ?", id));
                jdbc.update("DELETE FROM master.tech WHERE tech_id = ?", existingCode);
                if (!createdRules.isEmpty()) {
                    if (catalogBefore.isEmpty()) {
                        jdbc.update("DELETE FROM dictionary.catalog WHERE catalog_id = 1 AND revision = 1");
                    } else {
                        var before = catalogBefore.getFirst();
                        jdbc.update("""
                                UPDATE dictionary.catalog SET revision = ?, updated_at = ?
                                 WHERE catalog_id = 1 AND revision = CAST(? AS bigint) + 1
                                """, before.get("revision"), before.get("updated_at"), before.get("revision"));
                    }
                }
            });
        }
    }

    private boolean waitingOnCatalogLock(CompletableFuture<Integer> waitingPid, Future<?> pending) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!pending.isDone() && System.nanoTime() < deadline) {
            Integer pid = waitingPid.getNow(null);
            if (pid != null && Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM pg_locks
                         WHERE pid = ? AND locktype = 'advisory' AND NOT granted
                           AND pg_backend_pid() = ANY(pg_blocking_pids(pid))
                    )
                    """, Boolean.class, pid))) {
                return true;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
        return false;
    }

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
                            "tech", name, null, null, null, null, null, null, null, "ZMC 분류", null));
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
