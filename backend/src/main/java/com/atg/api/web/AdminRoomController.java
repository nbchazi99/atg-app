package com.atg.api.web;

import com.atg.api.model.Room;
import com.atg.api.model.User;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.repo.RoomRepository;
import com.atg.api.repo.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/rooms")
public class AdminRoomController extends BaseController {

    private final RoomRepository rooms;
    private final RealtimeHub realtime;

    public AdminRoomController(UserRepository users, RoomRepository rooms, RealtimeHub realtime) {
        super(users);
        this.rooms = rooms;
        this.realtime = realtime;
    }

    @PatchMapping("/{roomId}/status")
    public Map<String, Object> setRoomOpen(
            @PathVariable Long roomId, @Valid @RequestBody Dtos.RoomStateReq req) {
        User admin = me();
        if (admin.getRole() != User.Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required");
        }
        Room room = rooms.findById(roomId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Room not found"));
        room.setOpen(req.open());
        room.setLastActivityAt(LocalDateTime.now(ZoneOffset.UTC));
        rooms.save(room);
        realtime.publish(RealtimeHub.ROOMS, Map.of("roomId", roomId, "kind", "status"));
        return Map.of("id", roomId, "open", room.isOpen());
    }
}
