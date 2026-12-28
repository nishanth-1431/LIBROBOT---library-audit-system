package com.librobot.inventory;

import com.librobot.common.TenantContext;
import com.librobot.inventory.dto.ShelvesResponse;
import com.librobot.inventory.dto.UpdateShelfMapRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShelfServiceTest {

    @Mock
    private ShelfRepository shelfRepository;

    @Mock
    private BookRepository bookRepository;

    @InjectMocks
    private ShelfService shelfService;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("getShelves returns sorted department-to-shelf map and shelvesInUse")
    void getShelves_Success() {
        Shelf s1 = new Shelf("default-tenant", "F1", "Electronics", "Electronics Shelf");
        Shelf s2 = new Shelf("default-tenant", "C1", "Computer Science", "Computer Science Shelf");
        when(shelfRepository.findAllByTenantId("default-tenant")).thenReturn(List.of(s1, s2));
        when(bookRepository.findDistinctShelfCodesByTenantId("default-tenant")).thenReturn(List.of("C1", "F1"));

        ShelvesResponse response = shelfService.getShelves();

        assertThat(response.shelfMap()).containsEntry("Computer Science", "C1");
        assertThat(response.shelfMap()).containsEntry("Electronics", "F1");
        assertThat(response.shelvesInUse()).containsExactly("C1", "F1");
        assertThat(response.shelves()).hasSize(2);
    }

    @Test
    @DisplayName("updateShelfMap rejects duplicate shelf codes across departments")
    void updateShelfMap_DuplicateShelfCode_ThrowsBadRequest() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("Physics", "H1");
        map.put("Mathematics", "H1");

        assertThatThrownBy(() -> shelfService.updateShelfMap(new UpdateShelfMapRequest(map)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("H1");

        verify(shelfRepository, never()).save(any());
    }

    @Test
    @DisplayName("updateShelfMap removes dropped codes, updates existing, and saves new shelves")
    void updateShelfMap_UpsertsAndDeletesAtomically() {
        Shelf existingC1 = new Shelf("default-tenant", "C1", "CS Old", "CS Old Shelf");
        Shelf existingOld = new Shelf("default-tenant", "Z9", "Obsolete", "Obsolete Shelf");

        when(shelfRepository.findAllByTenantId("default-tenant"))
                .thenReturn(List.of(existingC1, existingOld))
                .thenReturn(List.of(
                        new Shelf("default-tenant", "C1", "Computer Science", "Computer Science Shelf"),
                        new Shelf("default-tenant", "E1", "Mechanical Engineering", "Mechanical Engineering Shelf")
                ));
        when(bookRepository.findDistinctShelfCodesByTenantId("default-tenant")).thenReturn(List.of("C1"));

        Map<String, String> map = new LinkedHashMap<>();
        map.put("Computer Science", "C1");
        map.put("Mechanical Engineering", "E1");

        ShelvesResponse response = shelfService.updateShelfMap(new UpdateShelfMapRequest(map));

        verify(shelfRepository).deleteAll(List.of(existingOld));
        verify(shelfRepository).flush();
        verify(shelfRepository, times(2)).save(any(Shelf.class));
        assertThat(response.shelfMap()).hasSize(2);
        assertThat(response.shelfMap()).containsEntry("Computer Science", "C1");
        assertThat(response.shelfMap()).containsEntry("Mechanical Engineering", "E1");
    }
}
