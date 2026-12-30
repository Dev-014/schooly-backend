package com.school.erp.service.superadmin;

import com.school.erp.dto.crm.CrmDashboardStatsDto;
import com.school.erp.dto.crm.CrmLeadDto;
import com.school.erp.dto.crm.PublicInquiryRequest;
import com.school.erp.entity.crm.CrmLead;
import com.school.erp.entity.crm.CrmLeadSource;
import com.school.erp.entity.crm.CrmPipelineStage;
import com.school.erp.repository.crm.*;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.service.email.EmailMessage;
import com.school.erp.service.email.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class SalesCrmServiceTest {

    @Mock
    private CrmLeadRepository leadRepository;

    @Mock
    private CrmFollowUpRepository followUpRepository;

    @Mock
    private CrmDemoRepository demoRepository;

    @Mock
    private CrmQuotationRepository quotationRepository;

    @Mock
    private CrmActivityLogRepository activityLogRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EmailService emailService;

    @InjectMocks
    private SalesCrmService salesCrmService;

    @BeforeEach
    void setUp() {
    }

    @Test
    void testGetDashboardStats() {
        CrmLead lead1 = new CrmLead();
        lead1.setPipelineStage(CrmPipelineStage.NEW);

        CrmLead lead2 = new CrmLead();
        lead2.setPipelineStage(CrmPipelineStage.WON);
        
        when(leadRepository.count()).thenReturn(2L);
        when(leadRepository.findAll()).thenReturn(Arrays.asList(lead1, lead2));

        CrmDashboardStatsDto stats = salesCrmService.getDashboardStats();

        assertEquals(2L, stats.getTotalLeads());
        assertEquals(1L, stats.getNewLeads());
        assertEquals(1L, stats.getWonDeals());
        assertEquals(50.0, stats.getConversionRate());
    }

    @Test
    void testCreatePublicInquirySavesLeadAndQueuesEmail() {
        when(leadRepository.save(any(CrmLead.class))).thenAnswer(inv -> {
            CrmLead l = inv.getArgument(0);
            l.setId(42L);
            return l;
        });

        PublicInquiryRequest req = new PublicInquiryRequest();
        req.setName("Aarav Sharma");
        req.setEmail("principal@greenvalley.edu");
        req.setPhone("9876543210");
        req.setInstitution("Green Valley Public School");
        req.setSubject("School ERP demo inquiry");
        req.setMessage("We want a demo for 800 students next week.");

        CrmLeadDto result = salesCrmService.createPublicInquiry(req);

        assertEquals(42L, result.getId());
        assertEquals("Green Valley Public School", result.getSchoolName());
        assertEquals("Aarav Sharma", result.getPrincipalName());
        assertEquals("principal@greenvalley.edu", result.getEmail());
        assertEquals("9876543210", result.getMobile());
        assertEquals(CrmLeadSource.WEBSITE, result.getLeadSource());
        assertEquals(CrmPipelineStage.NEW, result.getPipelineStage());

        ArgumentCaptor<EmailMessage> mailCaptor = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emailService).sendAsync(mailCaptor.capture());
        assertEquals("help@dm-tech.in", mailCaptor.getValue().getTo());
        assertEquals("WEBSITE_INQUIRY", mailCaptor.getValue().getCategory());
        assertTrue(mailCaptor.getValue().getSubject().contains("School ERP demo inquiry"));
        assertTrue(mailCaptor.getValue().getTextBody().contains("Green Valley Public School"));
    }
}
