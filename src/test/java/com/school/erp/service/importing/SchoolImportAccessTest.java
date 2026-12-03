package com.school.erp.service.importing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.superadmin.EntitlementService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SchoolImportAccessTest {
    private final AuthContextService auth = mock(AuthContextService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SchoolImportService service = new SchoolImportService(auth, jdbc, new ObjectMapper(),
            mock(StudentPlacementImport.class), mock(EntitlementService.class),
            mock(SchoolMasterImport.class), mock(GuardianImport.class));

    @Test
    void rejectsSchoolAdminAccessToAnotherSchoolsJobsBeforeLookingUpRecords() {
        when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(5L, 11L, UserRole.ADMIN));

        assertThrows(ForbiddenException.class, () -> service.get(12L, 22L));
        assertThrows(ForbiddenException.class, () -> service.confirm(12L, 22L, "preview"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsImpersonatedAdminImportAccess() {
        when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(5L, 11L, UserRole.ADMIN, 8L));

        assertThrows(ForbiddenException.class, () -> service.history(11L, 0));
        verifyNoInteractions(jdbc);
    }
}
