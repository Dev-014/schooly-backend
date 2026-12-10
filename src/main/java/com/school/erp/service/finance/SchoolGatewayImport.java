package com.school.erp.service.finance;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.payment.byog.import-enabled", havingValue = "true")
class SchoolGatewayImport implements ApplicationRunner {
    private final SchoolGatewayService gateway;
    private final Environment environment;

    SchoolGatewayImport(SchoolGatewayService gateway, Environment environment) {
        this.gateway = gateway;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        gateway.importForSchool(environment.getRequiredProperty("SCHOOLY_BYOG_IMPORT_SCHOOL_ID", Long.class),
                environment.getRequiredProperty("SCHOOLY_BYOG_IMPORT_SCHOOL_CODE"),
                environment.getRequiredProperty("app.payment.razorpay.key-id"),
                environment.getRequiredProperty("app.payment.razorpay.key-secret"),
                environment.getRequiredProperty("SCHOOLY_BYOG_IMPORT_WEBHOOK_SECRET"));
    }
}
