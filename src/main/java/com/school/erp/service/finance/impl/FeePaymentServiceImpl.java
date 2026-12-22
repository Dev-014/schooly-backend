package com.school.erp.service.finance.impl;

import com.school.erp.dto.payment.*;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.finance.FeeDue;
import com.school.erp.entity.finance.FeePaymentAllocation;
import com.school.erp.entity.finance.GatewayTransactionLog;
import com.school.erp.entity.finance.Payment;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.service.finance.SchoolGatewayService;
import com.school.erp.service.auth.AuthorizationService;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.charset.StandardCharsets;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.superadmin.School;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.FeePaymentAllocationRepository;
import com.school.erp.repository.finance.GatewayTransactionLogRepository;
import com.school.erp.repository.finance.PaymentRepository;
import com.school.erp.repository.finance.SchoolAccountRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.service.finance.FeePaymentService;
import com.school.erp.service.finance.RazorpayGatewayService;
import com.school.erp.service.notification.NotificationService;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
@Slf4j
public class FeePaymentServiceImpl implements FeePaymentService {

    private final PaymentRepository paymentRepository;
    private final FeeDueRepository feeDueRepository;
    private final FeePaymentAllocationRepository feePaymentAllocationRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final SectionRepository sectionRepository;
    @Autowired
    private SchoolGatewayService schoolGateway;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AuthorizationService authorizationService;
    private final GatewayTransactionLogRepository gatewayTransactionLogRepository;
    private final RazorpayGatewayService razorpayGatewayService;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Autowired(required = false)
    private com.school.erp.service.exam.ExamAdmitCardService examAdmitCardService;

    @Autowired(required = false)
    private com.school.erp.repository.student.StudentParentRepository studentParentRepository;

    private void tryAutoGenerateAdmitCards(Long schoolId, Long studentId) {
        if (examAdmitCardService == null || schoolId == null || studentId == null) {
            return;
        }
        try {
            int created = examAdmitCardService.autoGenerateForStudentIfFeesPaid(schoolId, studentId);
            if (created > 0) {
                log.info("Auto-generated {} admit card(s) for student id={} in school id={} after fee settlement",
                        created, studentId, schoolId);
            }
        } catch (Exception ex) {
            log.warn("Auto admit card generation skipped for student id={}: {}", studentId, ex.getMessage());
        }
    }

    public FeePaymentServiceImpl(
            PaymentRepository paymentRepository,
            FeeDueRepository feeDueRepository,
            FeePaymentAllocationRepository feePaymentAllocationRepository,
            StudentRepository studentRepository,
            SchoolRepository schoolRepository) {
        this(paymentRepository, feeDueRepository, feePaymentAllocationRepository, studentRepository, schoolRepository, null, null, null, null);
    }

    @Autowired
    public FeePaymentServiceImpl(
            PaymentRepository paymentRepository,
            FeeDueRepository feeDueRepository,
            FeePaymentAllocationRepository feePaymentAllocationRepository,
            StudentRepository studentRepository,
            SchoolRepository schoolRepository,
            SectionRepository sectionRepository,
            SchoolAccountRepository schoolAccountRepository,
            GatewayTransactionLogRepository gatewayTransactionLogRepository,
            RazorpayGatewayService razorpayGatewayService) {
        this.paymentRepository = paymentRepository;
        this.feeDueRepository = feeDueRepository;
        this.feePaymentAllocationRepository = feePaymentAllocationRepository;
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.sectionRepository = sectionRepository;
        this.gatewayTransactionLogRepository = gatewayTransactionLogRepository;
        this.razorpayGatewayService = razorpayGatewayService;
    }

    @Override
    public PaymentResponse processPayment(FeePaymentRequest request) {
        com.school.erp.security.AuthenticatedUser currentUser = com.school.erp.security.AuthContextHolder.get();
        if (currentUser != null && currentUser.role() == com.school.erp.entity.auth.UserRole.PARENT && studentParentRepository != null) {
            boolean isAllowed = studentParentRepository.existsById(
                    new com.school.erp.entity.student.StudentParentId(request.getStudentId(), currentUser.userId())
            );
            if (!isAllowed) {
                throw new com.school.erp.exception.UnauthorizedException("You do not have permission to pay fees for this student");
            }
        }

        School school = schoolRepository.findById(request.getSchoolId())
                .orElseThrow(() -> new RuntimeException("School not found"));
        Student student = studentRepository.findById(request.getStudentId())
                .orElseThrow(() -> new RuntimeException("Student not found"));

        if (student.getSchool() == null || !school.getId().equals(student.getSchool().getId())) {
            throw new ForbiddenException("Student is unavailable in this school");
        }

        if (request.getFeeDueIds() != null && !request.getFeeDueIds().isEmpty()) {
            List<FeeDue> dues = feeDueRepository.lockByIds(request.getFeeDueIds());
            for (FeeDue due : dues) {
                if (due.getStudent() != null && !due.getStudent().getId().equals(student.getId())) {
                    throw new com.school.erp.exception.BadRequestException("Fee due with id " + due.getId() + " does not belong to the selected student");
                }
            }
        }

        Payment payment = new Payment();
        payment.setSchool(school);
        payment.setStudent(student);
        payment.setAmount(request.getTotalAmount());
        payment.setUnallocatedAmount(request.getTotalAmount());
        payment.setPaymentMode(request.getPaymentMethod());
        payment.setPaymentDate(request.getPaymentDate() != null ? request.getPaymentDate() : LocalDate.now());
        payment.setStatus("SUCCESS");
        payment.setVerificationStatus("APPROVED");
        payment.setReceiptNumber("REC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());

        payment = paymentRepository.save(payment);

        List<PaymentResponse.PaymentAllocationResponse> allocations = allocatePaymentToDues(payment, request.getFeeDueIds());

        tryAutoGenerateAdmitCards(school.getId(), student.getId());
        sendPaymentSuccessNotifications(school, student, payment);

        return mapToPaymentResponse(payment, student, allocations);
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // School-owned Razorpay checkout
    // ─────────────────────────────────────────────────────────────────────────────
    @Override
    public GatewayOrderResponse createOnlineOrder(GatewayOrderCreateRequest request) {
        Student student = studentRepository.findById(request.studentId())
                .orElseThrow(() -> new ForbiddenException("Student is unavailable"));
        requirePayer(student, request.schoolId());
        School school = student.getSchool();
        var credential = schoolGateway.active(school.getId());
        if (request.currency() != null && !"INR".equals(request.currency())) {
            throw new BadRequestException("Only INR fee payments are supported.");
        }

        var selected = new LinkedHashSet<>(request.feeDueIds());
        if (selected.isEmpty() || selected.contains(null) || selected.size() != request.feeDueIds().size()) {
            throw new BadRequestException("Select one or more distinct fees.");
        }
        var dues = feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(student.getId(), school.getId())
                .stream().filter(due -> selected.contains(due.getId())).toList();
        if (dues.size() != selected.size() || dues.stream().anyMatch(due -> outstanding(due).signum() <= 0)) {
            throw new BadRequestException("Some selected fees are no longer payable. Refresh fees and try again.");
        }
        BigDecimal amount = dues.stream().map(this::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
        long paise = paise(amount);
        // The UI totals decimal fees using JavaScript numbers. Compare at the gateway's paise precision.
        if (paise < 100 || amount.compareTo(request.totalAmount().setScale(2, java.math.RoundingMode.HALF_UP)) != 0) {
            throw new BadRequestException("The selected fee balance has changed. Refresh fees and try again.");
        }

        Payment payment = new Payment();
        payment.setSchool(school);
        payment.setStudent(student);
        payment.setAmount(amount);
        payment.setUnallocatedAmount(amount);
        payment.setPaymentMode("ONLINE");
        payment.setPaymentDate(LocalDate.now());
        payment.setStatus("PENDING");
        payment.setVerificationStatus("APPROVED");
        payment.setReceiptNumber("REC-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT));
        payment.setCurrency("INR");
        payment.setGatewayCredentialId(credential.id());
        payment = paymentRepository.saveAndFlush(payment);
        for (Long dueId : selected) {
            jdbc.update("insert into fee_payment_selected_due (payment_id, fee_due_id) values (?, ?)", payment.getId(), dueId);
        }

        String orderId = schoolGateway.createOrder(credential, paise, payment.getReceiptNumber());
        payment.setGatewayOrderId(orderId);
        logGatewayEvent("STUDENT_FEE", payment.getId(), school, "ORDER_CREATED", orderId, null, amount, "PENDING", null);
        String studentName = student.getFirstName() + (student.getLastName() == null ? "" : " " + student.getLastName());
        return new GatewayOrderResponse(orderId, payment.getId(), amount, paise, "INR", credential.keyId(),
                school.getName(), studentName, payment.getReceiptNumber(), null, false);
    }

    private BigDecimal outstanding(FeeDue due) {
        return due.getAmount().subtract(Objects.requireNonNullElse(due.getPaidAmount(), BigDecimal.ZERO))
                .subtract(Objects.requireNonNullElse(due.getDiscountAmount(), BigDecimal.ZERO));
    }

    private long paise(BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }

    private void requirePayer(Student student, Long requestedSchoolId) {
        var user = AuthContextHolder.get();
        if (user == null || student == null || student.getSchool() == null
                || !Objects.equals(user.schoolId(), student.getSchool().getId())
                || (requestedSchoolId != null && !Objects.equals(requestedSchoolId, user.schoolId()))) {
            throw new ForbiddenException("Student is unavailable in this school");
        }
        boolean allowed = (user.role() == UserRole.STUDENT && Objects.equals(user.userId(), student.getUserId()))
                || (user.role() == UserRole.PARENT && studentParentRepository
                        .findByIdParentUserIdAndStudentId(user.userId(), student.getId()).isPresent());
        if (!allowed) throw new ForbiddenException("You cannot pay fees for this student");
    }

    @Override
    public GatewayVerificationResponse verifyOnlinePayment(GatewayPaymentVerifyRequest request) {
        Payment payment = paymentRepository.lockById(request.internalPaymentId())
                .orElseThrow(() -> new ForbiddenException("Payment is unavailable"));
        requirePayer(payment.getStudent(), request.schoolId());
        if (!Objects.equals(payment.getSchool().getId(), payment.getStudent().getSchool().getId())
                || !"ONLINE".equals(payment.getPaymentMode()) || payment.getGatewayOrderId() == null
                || !payment.getGatewayOrderId().equals(request.razorpayOrderId())) {
            throw new ForbiddenException("Payment order does not match");
        }

        UUID credentialId = payment.getGatewayCredentialId();
        String paymentId = request.razorpayPaymentId();
        if (credentialId == null) {
            if (!razorpayGatewayService.verifySignature(payment.getGatewayOrderId(), paymentId, request.razorpaySignature())) {
                throw new BadRequestException("Payment signature verification failed.");
            }
        } else {
            var credential = schoolGateway.byId(credentialId);
            if (credential.schoolId() != payment.getSchool().getId()
                    || !schoolGateway.verifyCheckout(credential, payment.getGatewayOrderId(), paymentId, request.razorpaySignature())) {
                throw new BadRequestException("Payment signature verification failed.");
            }
            if (!"SUCCESS".equals(payment.getStatus())) {
                checkCaptured(payment, paymentId, schoolGateway.fetchPayment(credential, paymentId));
            }
        }
        settle(payment, paymentId);
        return new GatewayVerificationResponse(true, payment.getId(), payment.getReceiptNumber(), "SUCCESS",
                payment.getAmount(), "Payment successfully verified and settled.");
    }

    private void checkCaptured(Payment payment, String paymentId, JSONObject captured) {
        if (!"captured".equals(captured.optString("status"))
                || !paymentId.equals(captured.optString("id"))
                || !payment.getGatewayOrderId().equals(captured.optString("order_id"))
                || paise(payment.getAmount()) != captured.optLong("amount", -1)
                || !payment.getCurrency().equals(captured.optString("currency"))) {
            throw new BadRequestException("Razorpay has not confirmed this payment. Check your payment history before retrying.");
        }
    }

    private void settle(Payment payment, String paymentId) {
        if ("SUCCESS".equals(payment.getStatus())) {
            if (!paymentId.equals(payment.getGatewayPaymentId())) {
                throw new BadRequestException("Payment was already settled under a different reference.");
            }
            return;
        }
        if (!"PENDING".equals(payment.getStatus())
                && !(payment.getGatewayCredentialId() == null && "FAILED".equals(payment.getStatus()))) {
            throw new BadRequestException("This payment can no longer be settled.");
        }

        List<Long> dueIds = payment.getGatewayCredentialId() == null
                ? feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(payment.getStudent().getId(),
                        payment.getSchool().getId()).stream().map(FeeDue::getId).toList()
                : jdbc.queryForList("select fee_due_id from fee_payment_selected_due where payment_id = ?",
                        Long.class, payment.getId());
        payment.setStatus("SUCCESS");
        payment.setGatewayPaymentId(paymentId);
        payment.setTransactionId(paymentId);
        paymentRepository.save(payment);
        allocatePaymentToDues(payment, dueIds);
        tryAutoGenerateAdmitCards(payment.getSchool().getId(), payment.getStudent().getId());
        sendPaymentSuccessNotifications(payment.getSchool(), payment.getStudent(), payment);
        logGatewayEvent("STUDENT_FEE", payment.getId(), payment.getSchool(), "PAYMENT_SETTLED",
                payment.getGatewayOrderId(), paymentId, payment.getAmount(), "SUCCESS", null);
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Track A: Offline Hybrid Payment Submission (with Document/Receipt Proof)
    // ─────────────────────────────────────────────────────────────────────────────
    @Override
    public PaymentResponse submitOfflinePayment(OfflinePaymentSubmissionRequest request, Long submittedByUserId) {
        Student student = studentRepository.findById(request.studentId())
                .orElseThrow(() -> new ForbiddenException("Student is unavailable"));
        var actor = AuthContextHolder.get();
        School school = student.getSchool();
        boolean canCollect = actor != null && school != null && Objects.equals(actor.schoolId(), school.getId())
                && (request.schoolId() == null || request.schoolId().equals(school.getId()))
                && (actor.role() == UserRole.SUPER_ADMIN
                    || authorizationService.hasPermission(school.getId(), actor.userId(), "fees.fee_invoice.edit"));
        if (!canCollect) requirePayer(student, request.schoolId());

        boolean isCashierDirect = canCollect && "CASH".equalsIgnoreCase(request.paymentMode());
        if (isCashierDirect && request.feeDueIds() != null && !request.feeDueIds().isEmpty()) {
            List<FeeDue> selected = feeDueRepository.lockByIds(request.feeDueIds());
            if (selected.size() != new HashSet<>(request.feeDueIds()).size()
                    || selected.stream().anyMatch(due -> !student.getId().equals(due.getStudent().getId())
                            || !school.getId().equals(due.getSchool().getId()))) {
                throw new ForbiddenException("Selected fees are unavailable in this school");
            }
        }

        Payment payment = new Payment();
        payment.setSchool(school);
        payment.setStudent(student);
        payment.setAmount(request.totalAmount());
        payment.setUnallocatedAmount(request.totalAmount());
        payment.setPaymentMode(request.paymentMode().toUpperCase());
        payment.setPaymentDate(request.paymentDate() != null ? request.paymentDate() : LocalDate.now());
        payment.setTransactionId(request.referenceNumber());
        payment.setReceiptNumber("REC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        payment.setReceiptFileId(request.receiptFileId());
        payment.setVerificationNote(request.note());

        if (isCashierDirect) {
            // Cash counter payments collected by staff are instantly approved
            payment.setStatus("SUCCESS");
            payment.setVerificationStatus("APPROVED");
            payment.setVerifiedBy(submittedByUserId);
            payment.setVerifiedAt(LocalDateTime.now());
            payment = paymentRepository.save(payment);

            List<PaymentResponse.PaymentAllocationResponse> allocations = allocatePaymentToDues(payment, request.feeDueIds());
            tryAutoGenerateAdmitCards(school.getId(), student.getId());
            sendPaymentSuccessNotifications(school, student, payment);
            return mapToPaymentResponse(payment, student, allocations);
        } else {
            // Cheques, NEFTs, or parent offline uploads enter verification queue
            payment.setStatus("PENDING");
            payment.setVerificationStatus("PENDING_VERIFICATION");
            payment = paymentRepository.save(payment);

            log.info("Offline payment of ₹{} submitted for student id={}, awaiting accountant verification",
                    payment.getAmount(), student.getId());
            return mapToPaymentResponse(payment, student, Collections.emptyList());
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Track A: Offline Accountant Verification Queue
    // ─────────────────────────────────────────────────────────────────────────────
    @Override
    @Transactional(readOnly = true)
    public Page<PaymentResponse> getPendingVerifications(Long schoolId, Pageable pageable) {
        Page<Payment> pendingList = paymentRepository.findBySchoolIdAndVerificationStatusOrderByCreatedAtDesc(
                schoolId, "PENDING_VERIFICATION", pageable
        );

        return pendingList.map(payment -> {
            Student s = payment.getStudent();
            String studentName = s != null ? (s.getFirstName() + " " + (s.getLastName() != null ? s.getLastName() : "")) : "Student";
            String className = (s != null && s.getSchoolClass() != null) ? s.getSchoolClass().getName() : "";

            return new PaymentResponse(
                    payment.getId(),
                    payment.getSchool().getId(),
                    payment.getAmount(),
                    payment.getPaymentMode(),
                    payment.getTransactionId(),
                    payment.getStatus(),
                    payment.getReceiptNumber(),
                    studentName,
                    className,
                    payment.getPaymentDate(),
                    payment.getCreatedAt(),
                    Collections.emptyList(),
                    payment.getVerificationStatus(),
                    payment.getVerificationNote(),
                    payment.getReceiptFileId()
            );
        });
    }

    @Override
    public PaymentResponse verifyOfflinePayment(Long paymentId, OfflinePaymentVerificationRequest request, Long verifiedByUserId) {
        Payment payment = paymentRepository.lockById(paymentId)
                .orElseThrow(() -> new ForbiddenException("Payment is unavailable"));
        var actor = AuthContextHolder.get();
        if (actor == null || !Objects.equals(actor.schoolId(), payment.getSchool().getId())) {
            throw new ForbiddenException("Payment is unavailable in this school");
        }

        if (!"PENDING_VERIFICATION".equalsIgnoreCase(payment.getVerificationStatus())) {
            throw new IllegalStateException("Payment is not in PENDING_VERIFICATION state (current: " + payment.getVerificationStatus() + ")");
        }

        payment.setVerifiedBy(verifiedByUserId);
        payment.setVerifiedAt(LocalDateTime.now());
        if (request.verificationNote() != null) {
            payment.setVerificationNote(request.verificationNote());
        }

        if (Boolean.TRUE.equals(request.approved())) {
            payment.setVerificationStatus("APPROVED");
            payment.setStatus("SUCCESS");
            payment = paymentRepository.save(payment);

            // Fetch unpaid dues and allocate
            List<FeeDue> studentDues = feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(
                    payment.getStudent().getId(), payment.getSchool().getId()
            );
            List<Long> eligibleDueIds = studentDues.stream()
                    .filter(d -> !"PAID".equalsIgnoreCase(d.getStatus()))
                    .map(FeeDue::getId)
                    .toList();

            List<PaymentResponse.PaymentAllocationResponse> allocations = allocatePaymentToDues(payment, eligibleDueIds);
            tryAutoGenerateAdmitCards(payment.getSchool().getId(), payment.getStudent().getId());
            sendPaymentSuccessNotifications(payment.getSchool(), payment.getStudent(), payment);

            return mapToPaymentResponse(payment, payment.getStudent(), allocations);
        } else {
            payment.setVerificationStatus("REJECTED");
            payment.setStatus("REJECTED");
            payment.setFailureReason(request.verificationNote() != null ? request.verificationNote() : "Offline payment proof rejected by accountant");
            payment = paymentRepository.save(payment);

            log.warn("Offline payment id={} was REJECTED by user id={}: {}", paymentId, verifiedByUserId, payment.getFailureReason());
            return mapToPaymentResponse(payment, payment.getStudent(), Collections.emptyList());
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Webhook Event Processing
    // ─────────────────────────────────────────────────────────────────────────────
    @Override
    public void processWebhookEvent(String payload, String signature) {
        if (signature == null || !signature.matches("[a-fA-F0-9]{64}")
                || !razorpayGatewayService.verifyWebhookSignature(payload, signature)) {
            throw new ForbiddenException("Invalid webhook signature");
        }
        JSONObject captured = capturedEntity(new JSONObject(payload));
        if (captured == null) return;
        String orderId = captured.optString("order_id");
        for (UUID credentialId : schoolGateway.platformCredentialsForOrder(orderId)) {
            settleSchoolWebhook(schoolGateway.byId(credentialId), captured);
        }
        paymentRepository.findByGatewayOrderIdAndGatewayCredentialIdIsNull(orderId)
                .ifPresent(payment -> {
                    String paymentId = captured.optString("id");
                    checkCaptured(payment, paymentId, captured);
                    settle(payment, paymentId);
                });
    }

    @Override
    public void processSchoolWebhook(UUID credentialId, byte[] payload, String signature) {
        var credential = schoolGateway.byId(credentialId);
        if (!schoolGateway.verifyWebhook(credential, payload, signature)) {
            throw new ForbiddenException("Invalid webhook signature");
        }
        JSONObject event = new JSONObject(new String(payload, StandardCharsets.UTF_8));
        JSONObject captured = capturedEntity(event);
        if (captured == null) return;
        if ("PENDING".equals(credential.status())) {
            String paymentId = captured.optString("id");
            JSONObject confirmed = schoolGateway.fetchPayment(credential, paymentId);
            if (!"captured".equals(confirmed.optString("status")) || !paymentId.equals(confirmed.optString("id"))) {
                throw new BadRequestException("Razorpay could not confirm the webhook's captured payment.");
            }
            schoolGateway.activate(credential);
        }
        settleSchoolWebhook(credential, captured);
    }

    private void settleSchoolWebhook(SchoolGatewayService.Credential credential, JSONObject captured) {
        paymentRepository.findByGatewayOrderIdAndGatewayCredentialId(captured.optString("order_id"), credential.id())
                .ifPresent(payment -> {
                    if (credential.schoolId() != payment.getSchool().getId()) {
                        throw new ForbiddenException("Payment does not match this school");
                    }
                    String paymentId = captured.optString("id");
                    if (!"SUCCESS".equals(payment.getStatus())) {
                        checkCaptured(payment, paymentId, schoolGateway.fetchPayment(credential, paymentId));
                    }
                    settle(payment, paymentId);
                });
    }

    private JSONObject capturedEntity(JSONObject event) {
        return "payment.captured".equals(event.optString("event"))
                ? event.getJSONObject("payload").getJSONObject("payment").getJSONObject("entity") : null;
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Helper: Shared Waterfall Allocation Engine
    // ─────────────────────────────────────────────────────────────────────────────
    private List<PaymentResponse.PaymentAllocationResponse> allocatePaymentToDues(Payment payment, List<Long> feeDueIds) {
        BigDecimal remainingToAllocate = payment.getUnallocatedAmount() != null ? payment.getUnallocatedAmount() : payment.getAmount();
        List<PaymentResponse.PaymentAllocationResponse> allocations = new ArrayList<>();

        if (feeDueIds != null && !feeDueIds.isEmpty()) {
            List<FeeDue> dues = new ArrayList<>(feeDueRepository.lockByIds(feeDueIds));
            dues.sort(Comparator.comparing(FeeDue::getDueDate, Comparator.nullsLast(Comparator.naturalOrder())));

            for (FeeDue due : dues) {
                if (remainingToAllocate.compareTo(BigDecimal.ZERO) <= 0) break;
                if ("PAID".equals(due.getStatus())) continue;

                BigDecimal discount = due.getDiscountAmount() != null ? due.getDiscountAmount() : BigDecimal.ZERO;
                BigDecimal paid = due.getPaidAmount() != null ? due.getPaidAmount() : BigDecimal.ZERO;
                BigDecimal amountNeeded = due.getAmount().subtract(paid).subtract(discount);

                if (amountNeeded.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal allocated = amountNeeded.min(remainingToAllocate);
                    BigDecimal newPaid = paid.add(allocated);
                    due.setPaidAmount(newPaid);

                    if (newPaid.add(discount).compareTo(due.getAmount()) >= 0) {
                        due.setStatus("PAID");
                    } else if (newPaid.compareTo(BigDecimal.ZERO) > 0) {
                        due.setStatus("PARTIAL");
                    } else {
                        due.setStatus("UNPAID");
                    }
                    feeDueRepository.save(due);

                    FeePaymentAllocation allocation = new FeePaymentAllocation();
                    allocation.setPayment(payment);
                    allocation.setFeeDue(due);
                    allocation.setAllocatedAmount(allocated);
                    feePaymentAllocationRepository.save(allocation);

                    allocations.add(new PaymentResponse.PaymentAllocationResponse(due.getId(), due.getTitle(), allocated));
                    remainingToAllocate = remainingToAllocate.subtract(allocated);
                } else if (paid.add(discount).compareTo(due.getAmount()) >= 0) {
                    due.setStatus("PAID");
                    feeDueRepository.save(due);
                }
            }

            payment.setUnallocatedAmount(remainingToAllocate);
            paymentRepository.save(payment);
        }

        return allocations;
    }

    private void sendPaymentSuccessNotifications(School school, Student student, Payment payment) {
        if (notificationService == null) return;
        try {
            notificationService.notifyStudentAndParents(
                    school.getId(),
                    student,
                    NotificationType.FEE_PAYMENT_SUCCESS,
                    NotificationPriority.MEDIUM,
                    "Fee Payment",
                    "Fees has been paid for " + student.getName() + ".",
                    "Fee Payment",
                    "Fees has been paid for " + student.getName() + ".",
                    "/finance/payments",
                    "FEE_PAYMENT",
                    payment.getId(),
                    Map.of(
                            "paymentId", payment.getId(),
                            "receiptNumber", payment.getReceiptNumber(),
                            "amount", payment.getAmount(),
                            "studentId", student.getId()
                    )
            );

            notificationService.notifySchoolAdmins(
                    school.getId(),
                    NotificationType.FEE_PAYMENT_SUCCESS,
                    NotificationPriority.LOW,
                    "Fee Payment",
                    "Fees has been paid for " + student.getName() + ".",
                    "/finance/payments",
                    "View Payment",
                    "FEE_PAYMENT",
                    String.valueOf(payment.getId()),
                    Map.of(
                            "paymentId", payment.getId(),
                            "receiptNumber", payment.getReceiptNumber(),
                            "amount", payment.getAmount(),
                            "studentId", student.getId()
                    )
            );
        } catch (Exception e) {
            log.error("Failed to deliver fee payment notification: {}", e.getMessage());
        }
    }

    private void logGatewayEvent(String domain, Long refId, School school, String eventType, String orderId, String paymentId, BigDecimal amount, String status, String rawPayload) {
        try {
            GatewayTransactionLog gtl = new GatewayTransactionLog();
            gtl.setDomain(domain);
            gtl.setReferenceId(refId);
            gtl.setSchool(school);
            gtl.setGateway("RAZORPAY");
            gtl.setEventType(eventType);
            gtl.setGatewayOrderId(orderId);
            gtl.setGatewayPaymentId(paymentId);
            gtl.setAmount(amount);
            gtl.setStatus(status);
            gtl.setRawPayload(rawPayload);
            gatewayTransactionLogRepository.save(gtl);
        } catch (Exception e) {
            log.error("Failed to write gateway audit log: {}", e.getMessage());
        }
    }

    private PaymentResponse mapToPaymentResponse(Payment payment, Student student, List<PaymentResponse.PaymentAllocationResponse> allocations) {
        String studentName = student != null ? (student.getFirstName() + " " + (student.getLastName() != null ? student.getLastName() : "")) : "Student";
        String className = (student != null && student.getSchoolClass() != null) ? student.getSchoolClass().getName() : "";

        return new PaymentResponse(
                payment.getId(),
                payment.getSchool().getId(),
                payment.getAmount(),
                payment.getPaymentMode(),
                payment.getTransactionId(),
                payment.getStatus(),
                payment.getReceiptNumber(),
                studentName,
                className,
                payment.getPaymentDate(),
                payment.getCreatedAt(),
                allocations,
                payment.getVerificationStatus(),
                payment.getVerificationNote(),
                payment.getReceiptFileId()
        );
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Query Methods
    // ─────────────────────────────────────────────────────────────────────────────
    @Override
    public Page<PaymentResponse> getPaymentsBySchool(Long schoolId, String search, Pageable pageable) {
        Page<Payment> payments;
        if (search != null && !search.trim().isEmpty()) {
            payments = paymentRepository.findBySchoolIdAndSearch(schoolId, search, pageable);
        } else {
            payments = paymentRepository.findBySchoolIdOrderByCreatedAtDescIdDesc(schoolId, pageable);
        }

        List<Long> paymentIds = payments.getContent().stream().map(Payment::getId).toList();
        Map<Long, List<FeePaymentAllocation>> allocMap = paymentIds.isEmpty()
                ? Collections.emptyMap()
                : feePaymentAllocationRepository.findByPaymentIdIn(paymentIds).stream()
                .collect(Collectors.groupingBy(a -> a.getPayment().getId()));

        Map<Long, String> sectionNameMap = sectionRepository != null
                ? sectionRepository.findBySchoolId(schoolId).stream()
                .collect(Collectors.toMap(Section::getId, Section::getName, (a, b) -> a))
                : Collections.emptyMap();

        return payments.map(payment -> {
            List<PaymentResponse.PaymentAllocationResponse> allocations = allocMap
                    .getOrDefault(payment.getId(), Collections.emptyList())
                    .stream()
                    .map(alloc -> new PaymentResponse.PaymentAllocationResponse(
                            alloc.getFeeDue().getId(),
                            alloc.getFeeDue().getTitle(),
                            alloc.getAllocatedAmount()
                    )).toList();

            Student student = payment.getStudent();
            String studentName = "";
            if (student != null) {
                if (student.getFirstName() != null) {
                    studentName = student.getFirstName() + (student.getLastName() != null && !student.getLastName().isBlank() ? " " + student.getLastName() : "");
                } else if (student.getName() != null && !student.getName().isBlank()) {
                    studentName = student.getName();
                } else {
                    studentName = "Student " + (student.getAdmissionNo() != null ? student.getAdmissionNo() : student.getId());
                }
            }

            String classDisplay = "";
            if (student != null && student.getSchoolClass() != null) {
                classDisplay = student.getSchoolClass().getName();
                if (student.getSectionId() != null) {
                    String sec = sectionNameMap.get(student.getSectionId());
                    if (sec != null && !sec.isBlank()) {
                        String cleanSec = sec.replaceFirst("(?i)^section\\s+", "").trim();
                        classDisplay = classDisplay + " - Section " + cleanSec;
                    }
                }
            }

            return new PaymentResponse(
                    payment.getId(),
                    payment.getSchool().getId(),
                    payment.getAmount(),
                    payment.getPaymentMode(),
                    payment.getTransactionId(),
                    payment.getStatus(),
                    payment.getReceiptNumber(),
                    studentName,
                    classDisplay,
                    payment.getPaymentDate(),
                    payment.getCreatedAt(),
                    allocations,
                    payment.getVerificationStatus(),
                    payment.getVerificationNote(),
                    payment.getReceiptFileId()
            );
        });
    }

    @Override
    public Page<PaymentResponse> getPaymentsByStudent(Long studentId, Long schoolId, Pageable pageable) {
        Page<Payment> payments = paymentRepository.findBySchoolIdAndStudentId(schoolId, studentId, pageable);

        Map<Long, String> sectionNameMap = sectionRepository != null
                ? sectionRepository.findBySchoolId(schoolId).stream()
                .collect(Collectors.toMap(Section::getId, Section::getName, (a, b) -> a))
                : Collections.emptyMap();

        return payments.map(payment -> {
            List<PaymentResponse.PaymentAllocationResponse> allocations = feePaymentAllocationRepository.findByPaymentId(payment.getId())
                    .stream()
                    .map(alloc -> new PaymentResponse.PaymentAllocationResponse(
                            alloc.getFeeDue().getId(),
                            alloc.getFeeDue().getTitle(),
                            alloc.getAllocatedAmount()
                    )).toList();

            Student student = payment.getStudent();
            String studentName = "";
            if (student != null) {
                if (student.getFirstName() != null) {
                    studentName = student.getFirstName() + (student.getLastName() != null && !student.getLastName().isBlank() ? " " + student.getLastName() : "");
                } else if (student.getName() != null && !student.getName().isBlank()) {
                    studentName = student.getName();
                } else {
                    studentName = "Student " + (student.getAdmissionNo() != null ? student.getAdmissionNo() : student.getId());
                }
            }

            String classDisplay = "";
            if (student != null && student.getSchoolClass() != null) {
                classDisplay = student.getSchoolClass().getName();
                if (student.getSectionId() != null) {
                    String sec = sectionNameMap.get(student.getSectionId());
                    if (sec != null && !sec.isBlank()) {
                        String cleanSec = sec.replaceFirst("(?i)^section\\s+", "").trim();
                        classDisplay = classDisplay + " - Section " + cleanSec;
                    }
                }
            }

            return new PaymentResponse(
                    payment.getId(),
                    payment.getSchool().getId(),
                    payment.getAmount(),
                    payment.getPaymentMode(),
                    payment.getTransactionId(),
                    payment.getStatus(),
                    payment.getReceiptNumber(),
                    studentName,
                    classDisplay,
                    payment.getPaymentDate(),
                    payment.getCreatedAt(),
                    allocations,
                    payment.getVerificationStatus(),
                    payment.getVerificationNote(),
                    payment.getReceiptFileId()
            );
        });
    }
}
