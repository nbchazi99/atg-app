package com.atg.api.web;

import com.atg.api.model.Room;
import com.atg.api.model.RoomMessage;
import com.atg.api.model.RoomPost;
import com.atg.api.model.User;
import com.atg.api.realtime.RealtimeHub;
import com.atg.api.repo.RoomMessageRepository;
import com.atg.api.repo.RoomPostRepository;
import com.atg.api.repo.RoomRepository;
import com.atg.api.repo.UserRepository;
import com.atg.api.service.PushService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoomControllerMessagePushTest {

    private final UserRepository users = mock(UserRepository.class);
    private final RoomRepository rooms = mock(RoomRepository.class);
    private final RoomMessageRepository messages = mock(RoomMessageRepository.class);
    private final RoomPostRepository posts = mock(RoomPostRepository.class);
    private final RealtimeHub realtime = mock(RealtimeHub.class);
    private final PushService push = mock(PushService.class);
    private final User author = new User();
    private RoomController controller;

    @BeforeEach
    void setUp() {
        author.setId(7L);
        author.setName("Trader");
        author.setEmail("trader@example.com");
        author.setRole(User.Role.USER);
        author.setMembership(User.Membership.NONE);
        when(users.findByEmailIgnoreCase(author.getEmail())).thenReturn(Optional.of(author));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(author.getEmail(), null, List.of()));
        when(messages.save(any(RoomMessage.class))).thenAnswer(invocation -> {
            RoomMessage message = invocation.getArgument(0);
            message.setId(123L);
            return message;
        });
        when(rooms.save(any(Room.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(posts.save(any(RoomPost.class))).thenAnswer(invocation -> {
            RoomPost post = invocation.getArgument(0);
            if (post.getId() == null) post.setId(42L);
            return post;
        });
        controller = new RoomController(users, rooms, messages, posts, realtime, push);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void sendsTextMessagePushAfterSavingRoomMessage() {
        Room room = communityRoom();
        when(rooms.findById(1L)).thenReturn(Optional.of(room));

        RoomMessage sent = controller.send(1L, null, new Dtos.MessageReq("hello", null));

        assertThat(sent.getId()).isEqualTo(123L);
        verify(messages).save(sent);
        verify(push).notifyRoomMessage(room, author, sent);
    }

    @Test
    void sendsAttachmentMessagePushWhenMessageHasNoText() {
        Room room = communityRoom();
        when(rooms.findById(1L)).thenReturn(Optional.of(room));

        RoomMessage sent = controller.send(1L, null,
                new Dtos.MessageReq("", "https://atg.example/uploads/chart.png", "IMAGE"));

        verify(push).notifyRoomMessage(room, author, sent);
    }

    @Test
    void sendsPushForFirstMessageInNewThread() {
        Room room = communityRoom();
        when(rooms.findById(1L)).thenReturn(Optional.of(room));

        controller.createThread(1L, new Dtos.CommunityThreadReq("Market chat", "Hello all"));

        verify(push).notifyRoomMessage(room, author, messages.findByRoomIdOrderByCreatedAtAsc(1L)
                .stream().findFirst().orElseThrow());
    }

    private static Room communityRoom() {
        Room room = new Room();
        room.setId(1L);
        room.setName("Community");
        return room;
    }
}
