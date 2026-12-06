package com.atg.api.web;

import com.atg.api.model.Room;
import com.atg.api.model.Signal;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.repo.*;
import com.atg.api.service.PushService;
import com.atg.api.service.WalletService;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminControllerSignalAudienceTest {

    private final SignalRepository signals = mock(SignalRepository.class);
    private final RoomRepository rooms = mock(RoomRepository.class);
    private final PushService push = mock(PushService.class);
    private AdminController controller;

    @BeforeEach
    void setUp() {
        when(signals.save(any(Signal.class))).thenAnswer(invocation -> {
            Signal signal = invocation.getArgument(0);
            signal.setId(1L);
            return signal;
        });
        when(rooms.save(any(Room.class))).thenAnswer(invocation -> {
            Room room = invocation.getArgument(0);
            room.setId(9L);
            return room;
        });
        controller = new AdminController(
                mock(UserRepository.class),
                mock(WalletService.class),
                mock(WalletTransactionRepository.class),
                mock(DepositRequestRepository.class),
                mock(WithdrawalRequestRepository.class),
                mock(PurchaseRequestRepository.class),
                signals,
                rooms,
                mock(RoomMessageRepository.class),
                mock(CourseRepository.class),
                mock(LessonRepository.class),
                mock(RealtimeHub.class),
                mock(com.atg.api.config.JwtService.class),
                mock(PasswordEncoder.class),
                push,
                mock(com.fasterxml.jackson.databind.ObjectMapper.class),
                mock(com.atg.api.service.PaymentService.class));
    }

    @Test
    void publishesSignalAndDispatchesPushForSupportedAudience() {
        Signal signal = controller.createSignal(signalRequest("deriv vip"));

        assertThat(signal.getRoomLabel()).isEqualTo("DERIV VIP");
        verify(push).notifyNewSignal(signal);
        verifyNoInteractions(rooms);
    }

    @Test
    void createsAndLinksAnOpenChatRoomForOpenFloorSignals() {
        Signal signal = controller.createSignal(signalRequest("open floor"));

        assertThat(signal.getRoomId()).isEqualTo(9L);
        ArgumentCaptor<Room> room = ArgumentCaptor.forClass(Room.class);
        verify(rooms).save(room.capture());
        assertThat(room.getValue().getName()).isEqualTo("EURUSD buy");
        assertThat(room.getValue().getAudience()).isEqualTo("OPEN FLOOR");
        verify(push).notifyNewSignal(signal);
    }

    @Test
    void updatesTheExistingSignalRoomWhenItsTitleChanges() {
        Signal signal = new Signal();
        signal.setId(1L);
        signal.setRoomId(9L);
        signal.setTitle("Old title");
        signal.setRoomLabel("OPEN FLOOR");
        Room room = new Room();
        room.setId(9L);
        when(signals.findById(1L)).thenReturn(Optional.of(signal));
        when(rooms.findById(9L)).thenReturn(Optional.of(room));

        Signal updated = controller.updateSignal(1L, new Dtos.SignalReq(
                "  Updated signal  ", "", "EURUSD", "BUY", "LIVE", "OPEN FLOOR",
                "1.0800", "1.0700", "1.0900", "M10", 1));

        ArgumentCaptor<Room> savedRoom = ArgumentCaptor.forClass(Room.class);
        verify(rooms).save(savedRoom.capture());
        assertThat(savedRoom.getValue().getId()).isEqualTo(9L);
        assertThat(savedRoom.getValue().getName()).isEqualTo("Updated signal");
        assertThat(updated.getRoomId()).isEqualTo(9L);
    }

    @Test
    void rejectsUnclassifiedOrArbitrarySignalAudiencesWithoutSendingPush() {
        assertThatThrownBy(() -> controller.createSignal(signalRequest(null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Choose OPEN FLOOR, Deriv VIP, or Weltrade VIP");
        assertThatThrownBy(() -> controller.createSignal(signalRequest("VIP room")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Choose OPEN FLOOR, Deriv VIP, or Weltrade VIP");
        verifyNoInteractions(push);
        verifyNoInteractions(rooms);
    }

    private static Dtos.SignalReq signalRequest(String audience) {
        return new Dtos.SignalReq(
                "EURUSD buy", "", "EURUSD", "BUY", "LIVE", audience,
                "1.0800", "1.0700", "1.0900", "M10", 1);
    }
}
