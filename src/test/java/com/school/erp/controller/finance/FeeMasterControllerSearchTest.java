package com.school.erp.controller.finance;

import com.school.erp.security.AuthContextService;
import com.school.erp.service.finance.FeeMasterService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.*;

class FeeMasterControllerSearchTest {
    @Test
    void searchesOnlyTheResolvedSchoolAndKeepsUnfilteredCallsCompatible() {
        var service = mock(FeeMasterService.class);
        var context = mock(AuthContextService.class);
        when(context.resolveSchoolId(99L)).thenReturn(4L);
        when(service.searchCategories(4L, "Tuition")).thenReturn(List.of());
        when(service.searchStructures(4L, 8L, "Grade")).thenReturn(List.of());
        when(service.getAllCategories(4L)).thenReturn(List.of());
        when(service.getAllStructures(4L, null)).thenReturn(List.of());
        var controller = new FeeMasterController(service, context);

        controller.getAllCategories(99L, "Tuition");
        controller.getAllStructures(99L, 8L, "Grade");
        controller.getAllCategories(99L, null);
        controller.getAllStructures(99L, null, " ");

        verify(service).searchCategories(4L, "Tuition");
        verify(service).searchStructures(4L, 8L, "Grade");
        verify(service).getAllCategories(4L);
        verify(service).getAllStructures(4L, null);
        verifyNoMoreInteractions(service);
    }
}
