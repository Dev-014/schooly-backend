package com.school.erp.service.finance;

import com.school.erp.controller.finance.PaymentSettingsController;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.PermissionAuthorizationInterceptor;
import com.school.erp.service.auth.AuthorizationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PaymentSettingsAuthorizationTest {
    @AfterEach
    void clearUser() {
        AuthContextHolder.clear();
    }

    @Test
    void viewCannotChangeCredentialsAndManageUsesActiveSchool() throws Exception {
        var auth = mock(AuthorizationService.class);
        var beans = new StaticListableBeanFactory();
        beans.addBean("authorization", auth);
        var interceptor = new PermissionAuthorizationInterceptor(beans.getBeanProvider(AuthorizationService.class));
        var gateway = mock(SchoolGatewayService.class);
        var controller = new PaymentSettingsController(gateway);
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        var view = new HandlerMethod(controller, PaymentSettingsController.class.getMethod("get"));
        var save = new HandlerMethod(controller, PaymentSettingsController.class.getMethod("save",
                PaymentSettingsController.SaveRequest.class));
        var disconnect = new HandlerMethod(controller, PaymentSettingsController.class.getMethod("disconnect"));

        AuthContextHolder.set(new AuthenticatedUser(81L, 99L, UserRole.STAFF));
        when(auth.hasPermission(99L, 81L, SchoolGatewayService.VIEW)).thenReturn(true);
        assertThat(interceptor.preHandle(request, response, view)).isTrue();
        assertThatThrownBy(() -> interceptor.preHandle(request, response, save)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> interceptor.preHandle(request, response, disconnect)).isInstanceOf(ForbiddenException.class);

        when(auth.hasPermission(99L, 81L, SchoolGatewayService.MANAGE)).thenReturn(true);
        assertThat(interceptor.preHandle(request, response, save)).isTrue();
        controller.save(new PaymentSettingsController.SaveRequest("public-key", "test-secret", "test-webhook"));
        verify(gateway).save(99L, 81L, "public-key", "test-secret", "test-webhook");
    }
}
