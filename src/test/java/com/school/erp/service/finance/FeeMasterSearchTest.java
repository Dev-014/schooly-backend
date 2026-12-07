package com.school.erp.service.finance;

import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.finance.CollectionPlanRepository;
import com.school.erp.repository.finance.FeeCategoryRepository;
import com.school.erp.repository.finance.FeeStructureItemRepository;
import com.school.erp.repository.finance.FeeStructureRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.service.finance.impl.FeeMasterServiceImpl;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.*;

class FeeMasterSearchTest {
    @Test
    void searchesWithinSchoolAndOptionalAcademicYear() {
        var categories = mock(FeeCategoryRepository.class);
        var structures = mock(FeeStructureRepository.class);
        when(categories.findBySchoolIdAndNameContainingIgnoreCase(4L, "Tuition")).thenReturn(List.of());
        when(structures.findBySchoolIdAndNameContainingIgnoreCase(4L, "Grade")).thenReturn(List.of());
        when(structures.findBySchoolIdAndAcademicYearIdAndNameContainingIgnoreCase(4L, 8L, "Grade")).thenReturn(List.of());
        var service = new FeeMasterServiceImpl(categories, structures, mock(FeeStructureItemRepository.class),
                mock(SchoolRepository.class), mock(SchoolClassRepository.class), mock(CollectionPlanRepository.class));

        service.searchCategories(4L, " Tuition ");
        service.searchStructures(4L, null, "Grade");
        service.searchStructures(4L, 8L, "Grade");

        verify(categories).findBySchoolIdAndNameContainingIgnoreCase(4L, "Tuition");
        verify(structures).findBySchoolIdAndNameContainingIgnoreCase(4L, "Grade");
        verify(structures).findBySchoolIdAndAcademicYearIdAndNameContainingIgnoreCase(4L, 8L, "Grade");
    }
}
