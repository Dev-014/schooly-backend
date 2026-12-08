package com.school.erp.service.finance;

import com.school.erp.dto.finance.SchoolAccountRequest;
import com.school.erp.dto.finance.SchoolAccountResponse;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.finance.SchoolAccount;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.finance.SchoolAccountRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SchoolAccountService {

    private final SchoolAccountRepository schoolAccountRepository;
    private final SchoolRepository schoolRepository;
    private final RazorpayGatewayService razorpayGatewayService;

    @Transactional
    public SchoolAccountResponse createAccount(Long schoolId, SchoolAccountRequest request) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));

        SchoolAccount account = new SchoolAccount();
        account.setSchool(school);
        account.setAccountName(request.getAccountName());
        account.setAccountType(request.getAccountType());
        account.setIsActive(request.getIsActive() != null ? request.getIsActive() : true);
        account.setAccountHolderName(request.getAccountHolderName());
        account.setBankAccountNumber(request.getBankAccountNumber());
        account.setIfscCode(request.getIfscCode());
        account.setBankName(request.getBankName());
        account.setBranchName(request.getBranchName());

        account = schoolAccountRepository.save(account);
        return mapToResponse(account);
    }

    @Transactional(readOnly = true)
    public List<SchoolAccountResponse> getAccounts(Long schoolId) {
        return schoolAccountRepository.findBySchoolId(schoolId)
                .stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public SchoolAccountResponse toggleActiveStatus(Long id, Long schoolId) {
        SchoolAccount account = schoolAccountRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        if (!account.getSchool().getId().equals(schoolId)) {
            throw new IllegalArgumentException("Account does not belong to the school");
        }

        account.setIsActive(!account.getIsActive());
        account = schoolAccountRepository.save(account);
        return mapToResponse(account);
    }

    @Transactional
    public SchoolAccountResponse linkRazorpayRouteAccount(Long id, Long schoolId) {
        SchoolAccount account = schoolAccountRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found"));

        if (!account.getSchool().getId().equals(schoolId)) {
            throw new IllegalArgumentException("Account does not belong to the school");
        }

        if (account.getRazorpayAccountId() != null && !account.getRazorpayAccountId().isBlank()) {
            return mapToResponse(account);
        }

        String razorpayAccountId = razorpayGatewayService.createRouteLinkedAccount(account.getSchool(), account);
        account.setRazorpayAccountId(razorpayAccountId);
        account.setRouteKycStatus(razorpayGatewayService.isSandbox() ? "ACTIVATED" : "UNDER_REVIEW");
        account = schoolAccountRepository.save(account);
        return mapToResponse(account);
    }

    private SchoolAccountResponse mapToResponse(SchoolAccount account) {
        SchoolAccountResponse response = new SchoolAccountResponse();
        response.setId(account.getId());
        response.setAccountName(account.getAccountName());
        response.setAccountType(account.getAccountType());
        response.setIsActive(account.getIsActive());
        response.setAccountHolderName(account.getAccountHolderName());
        response.setBankAccountNumber(account.getBankAccountNumber());
        response.setIfscCode(account.getIfscCode());
        response.setBankName(account.getBankName());
        response.setBranchName(account.getBranchName());
        response.setRazorpayAccountId(account.getRazorpayAccountId());
        response.setRouteKycStatus(account.getRouteKycStatus());
        return response;
    }
}
