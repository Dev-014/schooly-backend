package com.school.erp.controller.finance;

import com.school.erp.service.finance.FeePaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Public Razorpay webhook endpoint mirroring /api/v1/finance/payments/webhook.
 * Security is enforced via HMAC-SHA256 signature verification in FeePaymentService.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private final FeePaymentService feePaymentService;

    public WebhookController(FeePaymentService feePaymentService) {
        this.feePaymentService = feePaymentService;
    }

    @PostMapping("/razorpay/schools/{credentialId}")
    public ResponseEntity<String> handleSchoolWebhook(
            @PathVariable java.util.UUID credentialId,
            @RequestBody byte[] payload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        feePaymentService.processSchoolWebhook(credentialId, payload, signature);
        return ResponseEntity.ok("OK");
    }

    @PostMapping("/razorpay")
    public ResponseEntity<String> handleRazorpayWebhook(
            @RequestBody String payload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature) {
        feePaymentService.processWebhookEvent(payload, signature);
        return ResponseEntity.ok("OK");
    }
}
