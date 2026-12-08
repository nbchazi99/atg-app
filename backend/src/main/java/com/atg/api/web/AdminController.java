package com.atg.api.web;

import com.atg.api.config.JwtService;
import com.atg.api.model.*;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.repo.*;
import com.atg.api.service.PaymentService;
import com.atg.api.service.PushService;
import com.atg.api.service.WalletService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController extends BaseController {

    private static final List<String> SIGNAL_AUDIENCES = List.of(
            "OPEN FLOOR", "DERIV VIP", "WELTRADE VIP");

    private final WalletService wallet;
    private final WalletTransactionRepository transactions;
    private final DepositRequestRepository deposits;
    private final WithdrawalRequestRepository withdrawals;
    private final PurchaseRequestRepository purchases;
    private final SignalRepository signals;
    private final RoomRepository rooms;
    private final RoomMessageRepository roomMessages;
    private final CourseRepository courses;
    private final LessonRepository lessons;
    private final RealtimeHub realtime;
    private final JwtService jwt;
    private final PasswordEncoder encoder;
    private final PushService push;
    private final ObjectMapper objectMapper;
    private final PaymentService paymentService;

    public AdminController(UserRepository users, WalletService wallet,
                           WalletTransactionRepository transactions, DepositRequestRepository deposits,
                           WithdrawalRequestRepository withdrawals, PurchaseRequestRepository purchases,
                           SignalRepository signals, RoomRepository rooms,
                           RoomMessageRepository roomMessages,
                           CourseRepository courses, LessonRepository lessons,
                           RealtimeHub realtime, JwtService jwt, PasswordEncoder encoder,
                           PushService push, ObjectMapper objectMapper, PaymentService paymentService) {
        super(users);
        this.wallet = wallet;
        this.transactions = transactions;
        this.deposits = deposits;
        this.withdrawals = withdrawals;
        this.purchases = purchases;
        this.signals = signals;
        this.rooms = rooms;
        this.roomMessages = roomMessages;
        this.courses = courses;
        this.lessons = lessons;
        this.realtime = realtime;
        this.jwt = jwt;
        this.encoder = encoder;
        this.push = push;
        this.objectMapper = objectMapper;
        this.paymentService = paymentService;
    }

    @PutMapping("/account")
    public Dtos.AuthRes updateAccount(@Valid @RequestBody Dtos.AdminAccountReq req) {
        User admin = me();
        if (!encoder.matches(req.currentPassword(), admin.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Current password is incorrect");
        }
        if (req.name() != null) {
            if (req.name().isBlank()) throw bad("Name cannot be empty");
            admin.setName(req.name().trim());
        }
        if (req.phone() != null) admin.setPhone(req.phone().trim());
        String email = req.email() == null || req.email().isBlank() ? null : req.email().trim().toLowerCase();
        if (email != null && !email.equalsIgnoreCase(admin.getEmail())) {
            if (users.existsByEmailIgnoreCase(email)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
            }
            admin.setEmail(email);
        }
        if (req.password() != null && !req.password().isBlank()) {
            admin.setPasswordHash(encoder.encode(req.password()));
            admin.setTokenVersion(admin.getTokenVersion() + 1);
        }
        users.save(admin);
        realtime.publish(RealtimeHub.USERS,
                Map.of("userId", admin.getId(), "kind", "profile"));
        return new Dtos.AuthRes(jwt.generate(
                admin.getEmail(), admin.getRole().name(), admin.getTokenVersion()),
                Dtos.UserView.authenticated(admin));
    }

    @PostMapping("/users/{id}/assign-admin")
    public Dtos.UserView assignAdmin(@PathVariable Long id) {
        User user = users.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (user.getRole() != User.Role.ADMIN) {
            user.setRole(User.Role.ADMIN);
            user.setTokenVersion(user.getTokenVersion() + 1);
            users.save(user);
            realtime.publish(RealtimeHub.USERS, Map.of("userId", user.getId(), "kind", "role"));
        }
        return Dtos.UserView.of(user);
    }

    @GetMapping("/users")
    public List<Dtos.UserView> users() {
        return users.findAll().stream().map(Dtos.UserView::of).toList();
    }

    @PatchMapping("/users/{id}/membership")
    public Dtos.UserView setMembership(@PathVariable Long id, @RequestBody Dtos.MembershipReq req) {
        User user = users.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        user.setMembership(User.Membership.valueOf(req.membership().toUpperCase(Locale.ROOT)));
        users.save(user);
        realtime.publish(RealtimeHub.USERS, Map.of("userId", user.getId(), "kind", "membership"));
        realtime.publish(RealtimeHub.homeScope(user.getId()), Map.of("kind", "membership"));
        realtime.publish(RealtimeHub.ROOMS, Map.of("kind", "membership"));
        return Dtos.UserView.of(user);
    }

    @GetMapping("/requests")
    public Map<String, Object> requests() {
        Map<Long, String> userNames = new HashMap<>();
        users.findAll().forEach(user -> userNames.put(user.getId(), user.getName()));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("deposits", deposits.findAllByOrderByCreatedAtDesc().stream()
                .map(request -> requestWithUserName(request, request.getUserId(), userNames)).toList());
        res.put("withdrawals", withdrawals.findAllByOrderByCreatedAtDesc().stream()
                .map(request -> requestWithUserName(request, request.getUserId(), userNames)).toList());
        res.put("purchases", purchases.findAllByOrderByCreatedAtDesc().stream()
                .map(request -> requestWithUserName(request, request.getUserId(), userNames)).toList());
        res.put("transactions", transactions.findAll());
        return res;
    }

    private Map<String, Object> requestWithUserName(Object request, Long userId, Map<Long, String> userNames) {
        String userName = userNames.getOrDefault(userId, "Unknown client");
        Map<String, Object> data = objectMapper.convertValue(request, new TypeReference<>() {});
        data.put("userName", userName);

        // The mobile admin UI already renders these fields in each request title.
        if (request instanceof DepositRequest deposit) {
            data.put("broker", userName + " · " + deposit.getBroker());
        } else if (request instanceof WithdrawalRequest withdrawal) {
            data.put("payout", userName + " · " + withdrawal.getPayout());
        } else if (request instanceof PurchaseRequest purchase) {
            String type = switch (purchase.getType()) {
                case COURSE -> "Course";
                case VIP_DERIV -> "Deriv VIP";
                case VIP_WELTRADE -> "Weltrade VIP";
            };
            data.put("type", type + " · " + userName);
        }
        return data;
    }

    @PostMapping("/deposits/{id}/decide")
    public DepositRequest decideDeposit(@PathVariable Long id, @RequestBody Dtos.DecisionReq req) {
        DepositRequest decided = wallet.decideDeposit(id, req.approve(), req.note());
        realtime.publishWalletChange(decided.getUserId(), "deposit-decided");
        return decided;
    }

    @PostMapping("/withdrawals/{id}/decide")
    public WithdrawalRequest decideWithdrawal(@PathVariable Long id, @RequestBody Dtos.DecisionReq req) {
        WithdrawalRequest decided = wallet.decideWithdrawal(id, req.approve(), req.note());
        realtime.publishWalletChange(decided.getUserId(), "withdrawal-decided");
        return decided;
    }

    @PostMapping("/purchases/{id}/decide")
    public PurchaseRequest decidePurchase(@PathVariable Long id, @RequestBody Dtos.DecisionReq req) {
        PurchaseRequest decided = wallet.decidePurchase(id, req.approve(), req.note());
        realtime.publishWalletChange(decided.getUserId(), "purchase-decided");
        realtime.publish(RealtimeHub.USERS, Map.of("userId", decided.getUserId(), "kind", "purchase"));
        realtime.publish(RealtimeHub.ROOMS, Map.of("kind", "purchase"));
        realtime.publish(RealtimeHub.COURSES, Map.of("kind", "purchase"));
        return decided;
    }

    @GetMapping("/payments")
    public List<PaymentTransaction> payments(@RequestParam(name = "status", required = false)
                                             PaymentTransaction.Status status) {
        return paymentService.adminList(status);
    }

    @PostMapping("/payments/{orderId}/refund")
    public PaymentTransaction refund(@PathVariable String orderId, @RequestBody Dtos.RefundReq req) {
        return paymentService.refund(orderId, req.note());
    }

    @GetMapping("/signals")
    public List<Signal> allSignals() {
        return signals.findAllByOrderByCreatedAtDesc();
    }

    @PostMapping("/rooms")
    public Room createRoom(@Valid @RequestBody Dtos.RoomReq req) {
        Room room = new Room();
        room.setName(req.name().trim());
        room.setDescription(req.description() == null ? "" : req.description().trim());
        room.setPreview("");
        Room saved = rooms.save(room);
        realtime.publish(RealtimeHub.ROOMS, Map.of("roomId", saved.getId(), "kind", "created"));
        return saved;
    }

    @DeleteMapping("/rooms/{roomId}/messages/{messageId}")
    public Map<String, Object> deleteRoomMessage(@PathVariable Long roomId, @PathVariable Long messageId) {
        RoomMessage message = roomMessages.findById(messageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Message not found"));
        if (!roomId.equals(message.getRoomId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message does not belong to this room");
        }
        roomMessages.deleteById(messageId);
        realtime.publish(RealtimeHub.ROOMS, Map.of("roomId", roomId, "kind", "message-deleted"));
        realtime.publish(RealtimeHub.roomScope(roomId), Map.of("roomId", roomId, "kind", "message-deleted"));
        return Map.of("deleted", true);
    }

    @PostMapping("/signals")
    public Signal createSignal(@RequestBody Dtos.SignalReq req) {
        if (req.roomLabel() == null || req.roomLabel().isBlank()) {
            throw bad("Choose OPEN FLOOR, Deriv VIP, or Weltrade VIP for this signal");
        }
        Signal s = new Signal();
        apply(s, req);
        s.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        syncSignalRoom(s);
        Signal saved = signals.save(s);
        realtime.publish(RealtimeHub.SIGNALS, Map.of("signalId", saved.getId(), "kind", "created"));
        realtime.publish(RealtimeHub.HOME, Map.of("kind", "signals"));
        push.notifyNewSignal(saved);
        return saved;
    }

    @PutMapping("/signals/{id}")
    public Signal updateSignal(@PathVariable Long id, @RequestBody Dtos.SignalReq req) {
        Signal s = signals.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Signal not found"));
        apply(s, req);
        syncSignalRoom(s);
        Signal saved = signals.save(s);
        realtime.publish(RealtimeHub.SIGNALS, Map.of("signalId", saved.getId(), "kind", "updated"));
        realtime.publish(RealtimeHub.HOME, Map.of("kind", "signals"));
        return saved;
    }

    private void syncSignalRoom(Signal signal) {
        Room room = signal.getRoomId() == null
                ? null
                : rooms.findById(signal.getRoomId()).orElse(null);
        if (room == null && !"OPEN FLOOR".equals(signal.getRoomLabel())) return;
        if (signal.getTitle() == null || signal.getTitle().isBlank()) {
            throw bad("An Open Floor signal needs a title for its chat room");
        }
        boolean created = room == null;
        if (room == null) {
            room = new Room();
            room.setPreview("");
            room.setOpen(true);
        }
        room.setName(signal.getTitle().trim());
        room.setAudience(signal.getRoomLabel());
        Room savedRoom = rooms.save(room);
        if (signal.getRoomId() == null) {
            signal.setRoomId(savedRoom.getId());
        }
        realtime.publish(RealtimeHub.ROOMS,
                Map.of("roomId", savedRoom.getId(), "kind", created ? "created" : "updated"));
    }

    @DeleteMapping("/signals/{id}")
    public Map<String, Object> deleteSignal(@PathVariable Long id) {
        signals.deleteById(id);
        realtime.publish(RealtimeHub.SIGNALS, Map.of("signalId", id, "kind", "deleted"));
        realtime.publish(RealtimeHub.HOME, Map.of("kind", "signals"));
        return Map.of("deleted", true);
    }

    private void apply(Signal s, Dtos.SignalReq req) {
        if (req.title() != null) s.setTitle(req.title().trim());
        if (req.subtitle() != null) s.setSubtitle(req.subtitle());
        if (req.symbol() != null) s.setSymbol(req.symbol().toUpperCase(Locale.ROOT));
        if (req.side() != null) s.setSide(Signal.Side.valueOf(req.side().toUpperCase(Locale.ROOT)));
        if (req.status() != null) s.setStatus(Signal.Status.valueOf(req.status().toUpperCase(Locale.ROOT)));
        if (req.roomLabel() != null) {
            String audience = req.roomLabel().trim().toUpperCase(Locale.ROOT);
            s.setRoomLabel(SIGNAL_AUDIENCES.stream()
                    .filter(option -> option.equals(audience))
                    .findFirst()
                    .orElseThrow(() -> bad(
                            "Choose OPEN FLOOR, Deriv VIP, or Weltrade VIP for this signal")));
        }
        if (req.entry() != null) s.setEntry(req.entry());
        if (req.stopLoss() != null) s.setStopLoss(req.stopLoss());
        if (req.targets() != null) s.setTargets(req.targets());
        if (req.ruleName() != null) s.setRuleName(req.ruleName());
        if (req.participants() != null) s.setParticipants(req.participants());
    }

    @PostMapping("/courses")
    public Course createCourse(@RequestBody Dtos.CourseReq req) {
        if (req.price() == null) {
            throw bad("Course price is required");
        }
        if (req.price().signum() < 0) {
            throw bad("Course price cannot be negative");
        }
        Course c = new Course();
        c.setTitle(req.title());
        c.setSubtitle(req.subtitle());
        c.setDescription(req.description());
        c.setPrice(req.price());
        c.setLevel(req.level() == null ? "Beginner" : req.level());
        c.setImageUrl(req.imageUrl());
        courses.save(c);
        if (req.lessons() != null) {
            int i = 0;
            for (Dtos.LessonReq lr : req.lessons()) {
                Lesson l = new Lesson();
                l.setCourseId(c.getId());
                l.setTitle(lr.title());
                l.setDurationMin(lr.durationMin() == null ? 10 : lr.durationMin());
                l.setContent(lr.content());
                l.setVideoUrl(lr.videoUrl());
                l.setMaterialUrl(lr.materialUrl());
                l.setImageUrl(lr.imageUrl());
                l.setOrderIndex(i++);
                lessons.save(l);
            }
        }
        c.setLessonsCount((int) lessons.countByCourseId(c.getId()));
        Course saved = courses.save(c);
        realtime.publish(RealtimeHub.COURSES, Map.of("courseId", saved.getId(), "kind", "created"));
        return saved;
    }

    @DeleteMapping("/courses/{id}")
    public Map<String, Object> deleteCourse(@PathVariable Long id) {
        lessons.findByCourseIdOrderByOrderIndexAsc(id).forEach(lessons::delete);
        courses.deleteById(id);
        realtime.publish(RealtimeHub.COURSES, Map.of("courseId", id, "kind", "deleted"));
        return Map.of("deleted", true);
    }

    @GetMapping("/settings")
    public AppSettings getSettings() {
        return wallet.settings();
    }

    @PutMapping("/settings")
    public AppSettings updateSettings(@RequestBody Dtos.SettingsReq req) {
        AppSettings saved = wallet.updateSettings(req);
        realtime.publish(RealtimeHub.SETTINGS, Map.of("kind", "settings"));
        realtime.publish(RealtimeHub.HOME, Map.of("kind", "settings"));
        return saved;
    }
}
