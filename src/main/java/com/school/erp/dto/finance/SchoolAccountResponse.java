package com.school.erp.dto.finance;

import lombok.Data;

@Data
public class SchoolAccountResponse {
    private Long id;
    private String accountName;
    private String accountType;
    private Boolean isActive;
    private String accountHolderName;
    private String bankAccountNumber;
    private String ifscCode;
    private String bankName;
    private String branchName;
    private String razorpayAccountId;
    private String routeKycStatus;
}
