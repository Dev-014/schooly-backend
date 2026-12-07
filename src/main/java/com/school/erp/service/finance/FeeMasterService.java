package com.school.erp.service.finance;

import com.school.erp.dto.feecategory.FeeCategoryRequest;
import com.school.erp.dto.feecategory.FeeCategoryResponse;
import com.school.erp.dto.feestructure.FeeStructureRequest;
import com.school.erp.dto.feestructure.FeeStructureResponse;

import java.util.List;

public interface FeeMasterService {
    // Categories
    List<FeeCategoryResponse> getAllCategories(Long schoolId);
    List<FeeCategoryResponse> searchCategories(Long schoolId, String search);
    FeeCategoryResponse createCategory(FeeCategoryRequest request);
    FeeCategoryResponse updateCategory(Long id, Long schoolId, FeeCategoryRequest request);
    void deleteCategory(Long id, Long schoolId);

    // Structures
    List<FeeStructureResponse> getAllStructures(Long schoolId, Long academicYearId);
    List<FeeStructureResponse> searchStructures(Long schoolId, Long academicYearId, String search);
    FeeStructureResponse getStructureById(Long id, Long schoolId);
    FeeStructureResponse createStructure(FeeStructureRequest request);
    FeeStructureResponse updateStructure(Long id, Long schoolId, FeeStructureRequest request);
    void deleteStructure(Long id, Long schoolId);
}
