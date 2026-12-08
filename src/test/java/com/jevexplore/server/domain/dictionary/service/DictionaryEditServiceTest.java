package com.jevexplore.server.domain.dictionary.service;

import com.jevexplore.server.domain.dictionary.dto.DictionaryAliasRequest;
import com.jevexplore.server.domain.dictionary.repository.DictionaryEditRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class DictionaryEditServiceTest {
    @Test
    void UTF8로_표현할_수_없는_별칭은_사전에_접근하기_전에_거절한다() {
        DictionaryEditRepository repository = mock(DictionaryEditRepository.class);
        DictionaryEditService service = new DictionaryEditService(repository, new JsonMapper());
        String alias = "표기" + Character.MIN_HIGH_SURROGATE;

        assertThatThrownBy(() -> service.addAlias("reviewer", new DictionaryAliasRequest("tech", "S0001", alias)))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getErrorStatus()).isEqualTo(ErrorStatus.BAD_REQUEST));
        verifyNoInteractions(repository);
    }
}
