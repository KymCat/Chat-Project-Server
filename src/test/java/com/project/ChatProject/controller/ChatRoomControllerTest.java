package com.project.ChatProject.controller;

import com.project.ChatProject.dto.event.ChatMessageEvent;
import com.project.ChatProject.dto.event.ChatRoomEvent;
import com.project.ChatProject.dto.request.MessageReportRequest;
import com.project.ChatProject.dto.response.ChatMessageResponse;
import com.project.ChatProject.dto.response.ChatRoomInviteLinkResponse;
import com.project.ChatProject.dto.response.ChatRoomCreateResponse;
import com.project.ChatProject.dto.response.ChatRoomResponse;
import com.project.ChatProject.exception.CustomException;
import com.project.ChatProject.exception.ErrorCode;
import com.project.ChatProject.dto.response.ChatRoomMemberResponse;
import com.project.ChatProject.dto.response.CursorPageResponse;
import com.project.ChatProject.dto.response.DirectChatResponse;
import com.project.ChatProject.dto.response.DirectChatRoomResponse;
import com.project.ChatProject.dto.response.GroupChatRoomResponse;
import com.project.ChatProject.entity.enums.ChatMessageType;
import com.project.ChatProject.entity.enums.ChatRoomType;
import com.project.ChatProject.entity.enums.ChatRoomMemberRole;
import com.project.ChatProject.entity.enums.MessageReportReason;
import com.project.ChatProject.dto.result.ChatRoomNameUpdateResult;
import com.project.ChatProject.jwt.AccessTokenClaims;
import com.project.ChatProject.exception.GlobalExceptionHandler;
import com.project.ChatProject.invite.InviteLinkExpiration;
import com.project.ChatProject.publisher.ChatEventPublisher;
import com.project.ChatProject.service.ChatMessageService;
import com.project.ChatProject.service.ChatRoomInviteService;
import com.project.ChatProject.service.ChatRoomService;
import com.project.ChatProject.service.ReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ChatRoomControllerTest {

    @Mock
    private ChatRoomService chatRoomService;

    @Mock
    private ChatMessageService chatMessageService;

    @Mock
    private ChatRoomInviteService chatRoomInviteService;

    @Mock
    private ReportService reportService;

    @Mock
    private SimpMessagingTemplate template;

    @Mock
    private ChatEventPublisher publisher;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ChatRoomController controller =
                new ChatRoomController(
                        template,
                        chatRoomService,
                        chatMessageService,
                        chatRoomInviteService,
                        reportService,
                        publisher
                );

        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(
                        authenticationPrincipalResolver(claims())
                )
                .build();
    }

    @Test
    void createReturnsCreatedRoomAndDelegatesNormalizedName() throws Exception {
        ChatRoomCreateResponse response = new ChatRoomCreateResponse(
                10L,
                ChatRoomType.GROUP,
                "Backend"
        );
        when(chatRoomService.create(1L, "Backend"))
                .thenReturn(response);

        mockMvc.perform(post("/api/chat-rooms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  Backend  \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L))
                .andExpect(jsonPath("$.data.type").value("GROUP"))
                .andExpect(jsonPath("$.data.name").value("Backend"))
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(jsonPath("$.message").doesNotExist());

        verify(chatRoomService).create(1L, "Backend");
    }

    @Test
    void createRejectsBlankName() throws Exception {
        mockMvc.perform(post("/api/chat-rooms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());

        verify(chatRoomService, never()).create(1L, "");
    }

    @Test
    void createRejectsNameLongerThanThirtyCharactersAfterNormalization()
            throws Exception {
        String name = "a".repeat(31);

        mockMvc.perform(post("/api/chat-rooms")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  " + name + "  \"}"))
                .andExpect(status().isBadRequest());

        verify(chatRoomService, never()).create(1L, name);
    }

    @Test
    void getAvailableGroupChatRoomsReturnsAuthenticatedMemberRooms()
            throws Exception {
        Instant lastMessageAt = Instant.parse("2026-09-11T01:00:00Z");
        when(chatRoomService.getGroupChatRooms(1L))
                .thenReturn(List.of(
                        new GroupChatRoomResponse(
                                10L,
                                "Backend",
                                lastMessageAt
                        ),
                        new GroupChatRoomResponse(
                                11L,
                                "Java",
                                null
                        )
                ));

        mockMvc.perform(get("/api/chat-rooms/available"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].roomId").value(10L))
                .andExpect(jsonPath("$.data[0].name").value("Backend"))
                .andExpect(jsonPath("$.data[0].lastMessageAt").exists())
                .andExpect(jsonPath("$.data[1].roomId").value(11L))
                .andExpect(jsonPath("$.data[1].name").value("Java"))
                .andExpect(jsonPath("$.data[1].lastMessageAt").doesNotExist());

        verify(chatRoomService).getGroupChatRooms(1L);
    }

    @Test
    void joinReturnsSuccessAndBroadcastsCreatedSystemMessage() throws Exception {
        Instant createdAt = Instant.parse("2026-09-12T06:00:00Z");
        ChatMessageResponse chatMessage =
                new ChatMessageResponse(
                        100L,
                        10L,
                        null,
                        null,
                        ChatMessageType.SYSTEM,
                        "사용자님이 입장하였습니다.",
                        null,
                        createdAt,
                        null,
                        false
                );
        ChatMessageEvent event = ChatMessageEvent.created(chatMessage);
        when(chatRoomService.join(1L, 10L))
                .thenReturn(event);

        mockMvc.perform(post("/api/chat-rooms/10/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).join(1L, 10L);
        verify(publisher).publishMessage(event, 1L);
    }

    @Test
    void getMessagesReturnsCursorPage() throws Exception {
        Instant createdAt = Instant.parse("2026-09-14T06:00:00Z");
        ChatMessageResponse message = new ChatMessageResponse(
                90L,
                10L,
                1L,
                "사용자",
                ChatMessageType.TEXT,
                "안녕하세요",
                null,
                createdAt,
                null,
                false
        );
        CursorPageResponse<ChatMessageResponse> response =
                CursorPageResponse.of(List.of(message), 90L, true);
        when(chatRoomService.getMessages(10L, 100L, 1L, 20))
                .thenReturn(response);

        mockMvc.perform(get("/api/chat-rooms/10/messages")
                        .param("beforeMessageId", "100")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content[0].messageId").value(90L))
                .andExpect(jsonPath("$.data.content[0].content").value("안녕하세요"))
                .andExpect(jsonPath("$.data.nextCursor").value(90L))
                .andExpect(jsonPath("$.data.hasNext").value(true));

        verify(chatRoomService).getMessages(10L, 100L, 1L, 20);
    }

    @Test
    void getMessagesRejectsSizeOutsideAllowedRange() throws Exception {
        mockMvc.perform(get("/api/chat-rooms/10/messages").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/chat-rooms/10/messages").param("size", "61"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomService, never())
                .getMessages(any(Long.class), any(), any(Long.class), any(Integer.class));
    }

    @Test
    void searchMessagesReturnsCursorPage() throws Exception {
        Instant createdAt = Instant.parse("2026-10-12T06:00:00Z");
        ChatMessageResponse message = new ChatMessageResponse(
                90L,
                10L,
                1L,
                "사용자",
                ChatMessageType.TEXT,
                "Spring Security",
                null,
                createdAt,
                null,
                false
        );
        CursorPageResponse<ChatMessageResponse> response =
                CursorPageResponse.of(List.of(message), 90L, true);
        when(chatMessageService.searchMessages(
                1L,
                10L,
                "Spring",
                20,
                100L
        )).thenReturn(response);

        mockMvc.perform(get("/api/chat-rooms/10/messages/search")
                        .param("keyword", "Spring")
                        .param("size", "20")
                        .param("beforeMessageId", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content[0].messageId").value(90L))
                .andExpect(jsonPath("$.data.content[0].content")
                        .value("Spring Security"))
                .andExpect(jsonPath("$.data.nextCursor").value(90L))
                .andExpect(jsonPath("$.data.hasNext").value(true));

        verify(chatMessageService).searchMessages(
                1L,
                10L,
                "Spring",
                20,
                100L
        );
    }

    @Test
    void searchMessagesRejectsInvalidParameters() throws Exception {
        mockMvc.perform(get("/api/chat-rooms/10/messages/search")
                        .param("keyword", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/chat-rooms/10/messages/search")
                        .param("keyword", "a".repeat(101)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/chat-rooms/10/messages/search")
                        .param("keyword", "Spring")
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        mockMvc.perform(get("/api/chat-rooms/10/messages/search")
                        .param("keyword", "Spring")
                        .param("size", "61"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatMessageService, never()).searchMessages(
                any(Long.class),
                any(Long.class),
                any(String.class),
                any(Integer.class),
                any()
        );
    }

    @Test
    void leaveReturnsSuccessAndBroadcastsPersistedSystemMessage() throws Exception {
        Instant createdAt = Instant.parse("2026-09-14T09:00:00Z");
        ChatMessageResponse leaveMessage = new ChatMessageResponse(
                110L,
                10L,
                null,
                null,
                ChatMessageType.SYSTEM,
                "사용자님이 퇴장하였습니다.",
                null,
                createdAt,
                null,
                false
        );
        ChatMessageEvent event = ChatMessageEvent.created(leaveMessage);
        when(chatRoomService.leave(10L, 1L))
                .thenReturn(Optional.of(event));

        mockMvc.perform(delete("/api/chat-rooms/10/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).leave(10L, 1L);
        verify(publisher).publishMessage(event, 1L);
    }

    @Test
    void leaveDirectRoomReturnsSuccessWithoutBroadcast() throws Exception {
        when(chatRoomService.leave(10L, 1L))
                .thenReturn(Optional.empty());

        mockMvc.perform(delete("/api/chat-rooms/10/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).leave(10L, 1L);
        verifyNoInteractions(template);
    }

    @Test
    void getMembersReturnsChatRoomMemberList() throws Exception {
        Instant joinedAt = Instant.parse("2026-09-14T09:00:00Z");
        List<ChatRoomMemberResponse> response = List.of(
                new ChatRoomMemberResponse(
                        1L,
                        "사용자",
                        ChatRoomMemberRole.OWNER,
                        joinedAt
                ),
                new ChatRoomMemberResponse(
                        2L,
                        "비활성화된 회원",
                        ChatRoomMemberRole.MEMBER,
                        joinedAt.plusSeconds(60)
                )
        );
        when(chatRoomService.getMembers(10L, 1L)).thenReturn(response);

        mockMvc.perform(get("/api/chat-rooms/10/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].memberId").value(1L))
                .andExpect(jsonPath("$.data[0].displayName").value("사용자"))
                .andExpect(jsonPath("$.data[0].role").value("OWNER"))
                .andExpect(jsonPath("$.data[0].joinedAt").exists())
                .andExpect(jsonPath("$.data[1].displayName")
                        .value("비활성화된 회원"));

        verify(chatRoomService).getMembers(10L, 1L);
    }

    @Test
    void transferOwnershipReturnsSuccess() throws Exception {
        Instant createdAt = Instant.parse("2026-09-15T10:00:00Z");
        ChatMessageResponse ownerTransferMessage = new ChatMessageResponse(
                120L,
                10L,
                null,
                null,
                ChatMessageType.SYSTEM,
                "새방장님이 방장으로 위임되셨습니다.",
                null,
                createdAt,
                null,
                false
        );
        ChatMessageEvent event = ChatMessageEvent.created(ownerTransferMessage);
        when(chatRoomService.transferOwnership(10L, 1L, 2L))
                .thenReturn(event);

        mockMvc.perform(patch("/api/chat-rooms/10/owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newOwnerMemberId\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).transferOwnership(10L, 1L, 2L);
        verify(publisher).publishMessage(event, 2L);
    }

    @Test
    void deleteMessageReturnsSuccessAndBroadcastsDeletedEvent() throws Exception {
        Instant createdAt = Instant.parse("2026-09-16T10:00:00Z");
        ChatMessageResponse deletedMessage = new ChatMessageResponse(
                130L,
                10L,
                1L,
                "사용자",
                ChatMessageType.TEXT,
                null,
                null,
                createdAt,
                null,
                true
        );
        ChatMessageEvent event = ChatMessageEvent.deleted(deletedMessage);
        when(chatRoomService.deleteMessage(10L, 130L, 1L))
                .thenReturn(event);

        mockMvc.perform(delete("/api/chat-rooms/10/messages/130"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).deleteMessage(10L, 130L, 1L);
        verify(publisher).publishMessage(event, 1L);
    }

    @Test
    void editMessageReturnsSuccessAndBroadcastsUpdatedEvent() throws Exception {
        Instant createdAt = Instant.parse("2026-09-16T10:00:00Z");
        Instant editedAt = Instant.parse("2026-09-16T10:05:00Z");
        ChatMessageResponse editedMessage = new ChatMessageResponse(
                130L,
                10L,
                1L,
                "사용자",
                ChatMessageType.TEXT,
                "수정된 메시지",
                null,
                createdAt,
                editedAt,
                false
        );
        ChatMessageEvent event = ChatMessageEvent.updated(editedMessage);
        when(chatRoomService.editMessage(10L, 130L, 1L, "수정된 메시지"))
                .thenReturn(event);

        mockMvc.perform(patch("/api/chat-rooms/10/messages/130")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"수정된 메시지\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).editMessage(10L, 130L, 1L, "수정된 메시지");
        verify(publisher).publishMessage(event, 1L);
    }

    @Test
    void editMessageRejectsBlankContent() throws Exception {
        mockMvc.perform(patch("/api/chat-rooms/10/messages/130")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomService, never()).editMessage(
                any(Long.class),
                any(Long.class),
                any(Long.class),
                any(String.class)
        );
        verifyNoInteractions(publisher);
    }

    @Test
    void editMessageRejectsContentLongerThanOneThousandCharacters() throws Exception {
        String content = "a".repeat(1001);

        mockMvc.perform(patch("/api/chat-rooms/10/messages/130")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"" + content + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomService, never()).editMessage(
                any(Long.class),
                any(Long.class),
                any(Long.class),
                any(String.class)
        );
        verifyNoInteractions(publisher);
    }

    @Test
    void transferOwnershipRejectsMissingTargetMemberId() throws Exception {
        mockMvc.perform(patch("/api/chat-rooms/10/owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomService, never())
                .transferOwnership(any(Long.class), any(Long.class), any(Long.class));
        verifyNoInteractions(publisher);
    }

    @Test
    void updateReadPositionReturnsSuccess() throws Exception {
        mockMvc.perform(patch("/api/chat-rooms/10/read-position")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lastReadMessageId\":120}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).updateReadPosition(10L, 1L, 120L);
    }

    @Test
    void updateReadPositionRejectsMissingMessageId() throws Exception {
        mockMvc.perform(patch("/api/chat-rooms/10/read-position")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomService, never())
                .updateReadPosition(any(Long.class), any(Long.class), any(Long.class));
    }

    @Test
    void updateChatRoomNameReturnsSuccessAndBroadcastsRoomAndMessageEvents()
            throws Exception {
        Instant createdAt = Instant.parse("2026-09-21T10:00:00Z");
        ChatRoomEvent roomEvent = ChatRoomEvent.updated(10L, "새 채팅방");
        ChatMessageEvent messageEvent = ChatMessageEvent.created(
                new ChatMessageResponse(
                        140L,
                        10L,
                        null,
                        null,
                        ChatMessageType.SYSTEM,
                        "사용자님이 채팅방 이름을 '새 채팅방'(으)로 변경했습니다.",
                        null,
                        createdAt,
                        null,
                        false
                )
        );
        when(chatRoomService.updateChatRoomName(10L, 1L, "새 채팅방"))
                .thenReturn(new ChatRoomNameUpdateResult(roomEvent, messageEvent));

        mockMvc.perform(patch("/api/chat-rooms/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  새 채팅방  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).updateChatRoomName(10L, 1L, "새 채팅방");
        verify(publisher).publishChatRoomEvent(roomEvent);
        verify(publisher).publishMessage(messageEvent, 1L);
    }

    @Test
    void updateChatRoomNameRejectsBlankName() throws Exception {
        mockMvc.perform(patch("/api/chat-rooms/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomService, never()).updateChatRoomName(
                any(Long.class),
                any(Long.class),
                any(String.class)
        );
        verifyNoInteractions(publisher);
    }

    @Test
    void deleteChatRoomReturnsSuccessAndBroadcastsDeletedEvent()
            throws Exception {
        ChatRoomEvent event = ChatRoomEvent.deleted(10L, "Backend");
        when(chatRoomService.delete(10L, 1L)).thenReturn(event);

        mockMvc.perform(delete("/api/chat-rooms/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomService).delete(10L, 1L);
        verify(publisher).publishChatRoomEvent(event);
    }

    @Test
    void createInviteLinkReturnsCreatedLink() throws Exception {
        Instant expiresAt = Instant.parse("2026-10-16T00:00:00Z");
        ChatRoomInviteLinkResponse response = new ChatRoomInviteLinkResponse(
                10L,
                "invite-token",
                expiresAt
        );
        when(chatRoomInviteService.createInviteLink(
                10L,
                1L,
                InviteLinkExpiration.ONE_DAY
        )).thenReturn(response);

        mockMvc.perform(post("/api/chat-rooms/10/invite-links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiration\":\"ONE_DAY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L))
                .andExpect(jsonPath("$.data.token").value("invite-token"))
                .andExpect(jsonPath("$.data.expiresAt").exists());

        verify(chatRoomInviteService).createInviteLink(
                10L,
                1L,
                InviteLinkExpiration.ONE_DAY
        );
    }

    @Test
    void createInviteLinkRejectsMissingExpiration() throws Exception {
        mockMvc.perform(post("/api/chat-rooms/10/invite-links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(chatRoomInviteService, never()).createInviteLink(
                any(Long.class),
                any(Long.class),
                any(InviteLinkExpiration.class)
        );
    }

    @Test
    void getInviteLinkReturnsActiveLink() throws Exception {
        ChatRoomInviteLinkResponse response = new ChatRoomInviteLinkResponse(
                10L,
                "invite-token",
                Instant.parse("2026-10-16T00:00:00Z")
        );
        when(chatRoomInviteService.getLink(10L, 1L))
                .thenReturn(response);

        mockMvc.perform(get("/api/chat-rooms/10/invite-links"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L))
                .andExpect(jsonPath("$.data.token").value("invite-token"));

        verify(chatRoomInviteService).getLink(10L, 1L);
    }

    @Test
    void getChatRoomReturnsPreviewWithoutJoining() throws Exception {
        when(chatRoomService.getChatRoom(10L, 1L)).thenReturn(new ChatRoomResponse(
                10L, ChatRoomType.GROUP, "Backend", null, 3
        ));

        mockMvc.perform(get("/api/chat-rooms/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L))
                .andExpect(jsonPath("$.data.type").value("GROUP"))
                .andExpect(jsonPath("$.data.name").value("Backend"))
                .andExpect(jsonPath("$.data.memberCount").value(3))
                .andExpect(jsonPath("$.data.lastMessageAt").doesNotExist());

        verify(chatRoomService).getChatRoom(10L, 1L);
        verify(chatRoomService, never()).join(any(), any());
        verifyNoInteractions(publisher);
    }

    @Test
    void getChatRoomReturnsNotFoundForUnknownRoom() throws Exception {
        when(chatRoomService.getChatRoom(10L, 1L)).thenThrow(new CustomException(ErrorCode.CHAT_ROOM_NOT_FOUND));

        mockMvc.perform(get("/api/chat-rooms/10"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(ErrorCode.CHAT_ROOM_NOT_FOUND.getCode()));
        verifyNoInteractions(publisher);
    }

    @Test
    void joinInviteLinkRejectsInvalidTokenWithoutBroadcasting() throws Exception {
        when(chatRoomInviteService.joinInviteLink("invalid-token", 1L))
                .thenThrow(new CustomException(ErrorCode.CHAT_ROOM_INVITE_LINK_NOT_FOUND));

        mockMvc.perform(post("/api/chat-rooms/invite-links/invalid-token/join"))
                .andExpect(status().is(ErrorCode.CHAT_ROOM_INVITE_LINK_NOT_FOUND.getStatus().value()))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(ErrorCode.CHAT_ROOM_INVITE_LINK_NOT_FOUND.getCode()));
        verifyNoInteractions(publisher);
    }

    @Test
    void joinInviteLinkReturnsSuccessAndBroadcastsEnterMessage()
            throws Exception {
        ChatMessageResponse message = new ChatMessageResponse(
                150L,
                10L,
                null,
                null,
                ChatMessageType.SYSTEM,
                "사용자님이 입장하였습니다.",
                null,
                Instant.parse("2026-10-15T00:00:00Z"),
                null,
                false
        );
        ChatMessageEvent event = ChatMessageEvent.created(message);
        when(chatRoomInviteService.joinInviteLink("invite-token", 1L))
                .thenReturn(event);

        mockMvc.perform(post(
                        "/api/chat-rooms/invite-links/invite-token/join"
                ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(10L));

        verify(chatRoomInviteService)
                .joinInviteLink("invite-token", 1L);
        verify(publisher).publishMessage(event, 1L);
    }

    @Test
    void deleteInviteLinkReturnsSuccess() throws Exception {
        mockMvc.perform(delete("/api/chat-rooms/10/invite-links"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(chatRoomInviteService).deleteInviteLink(10L, 1L);
    }

    @Test
    void reissueInviteLinkReturnsNewLink() throws Exception {
        ChatRoomInviteLinkResponse response = new ChatRoomInviteLinkResponse(
                10L,
                "new-token",
                Instant.parse("2026-10-18T00:00:00Z")
        );
        when(chatRoomInviteService.reissueInviteLink(
                10L,
                1L,
                InviteLinkExpiration.THREE_DAYS
        )).thenReturn(response);

        mockMvc.perform(post("/api/chat-rooms/10/invite-links/reissue")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiration\":\"THREE_DAYS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L))
                .andExpect(jsonPath("$.data.token").value("new-token"));

        verify(chatRoomInviteService).reissueInviteLink(
                10L,
                1L,
                InviteLinkExpiration.THREE_DAYS
        );
    }

    @Test
    void findDirectChatRoomReturnsExistingRoomId() throws Exception {
        when(chatRoomService.findDirectChatRoom(1L, 2L))
                .thenReturn(DirectChatRoomResponse.found(10L));

        mockMvc.perform(get("/api/chat-rooms/direct")
                        .param("targetMemberId", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L));

        verify(chatRoomService).findDirectChatRoom(1L, 2L);
    }

    @Test
    void findDirectChatRoomReturnsNullWhenRoomDoesNotExist()
            throws Exception {
        when(chatRoomService.findDirectChatRoom(1L, 2L))
                .thenReturn(DirectChatRoomResponse.notFound());

        mockMvc.perform(get("/api/chat-rooms/direct")
                        .param("targetMemberId", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").doesNotExist());

        verify(chatRoomService).findDirectChatRoom(1L, 2L);
    }

    @Test
    void findDirectChatRoomRejectsMissingTargetMemberId()
            throws Exception {
        mockMvc.perform(get("/api/chat-rooms/direct"))
                .andExpect(status().isBadRequest());

        verify(chatRoomService, never()).findDirectChatRoom(
                any(Long.class),
                any(Long.class)
        );
    }

    @Test
    void sendDirectMessageReturnsRoomAndMessage() throws Exception {
        ChatMessageResponse message = new ChatMessageResponse(
                100L,
                10L,
                1L,
                "sender",
                ChatMessageType.TEXT,
                "hello",
                null,
                Instant.parse("2026-11-04T00:00:00Z"),
                null,
                false
        );
        DirectChatResponse response = DirectChatResponse.of(10L, message);
        when(chatRoomService.sendDirectMessage(1L, 2L, "hello"))
                .thenReturn(response);

        mockMvc.perform(post("/api/chat-rooms/direct/message")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetMemberId": 2,
                                  "content": "hello"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.roomId").value(10L))
                .andExpect(jsonPath("$.data.message.messageId").value(100L))
                .andExpect(jsonPath("$.data.message.content").value("hello"));

        verify(chatRoomService).sendDirectMessage(1L, 2L, "hello");
        verify(template).convertAndSendToUser(
                "2",
                "/queue/direct-messages",
                response
        );
    }

    @Test
    void sendDirectMessageRejectsBlankContent() throws Exception {
        mockMvc.perform(post("/api/chat-rooms/direct/message")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetMemberId": 2,
                                  "content": "   "
                                }
                                """))
                .andExpect(status().isBadRequest());

        verify(chatRoomService, never()).sendDirectMessage(
                any(Long.class),
                any(Long.class),
                any(String.class)
        );
    }

    @Test
    void reportMessageReturnsCreatedAndDelegatesAuthenticatedMember() throws Exception {
        mockMvc.perform(post("/api/chat-rooms/10/messages/100/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reason": "ABUSE",
                                  "detail": null
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        verify(reportService).report(
                1L,
                10L,
                100L,
                new MessageReportRequest(
                        MessageReportReason.ABUSE,
                        null
                )
        );
    }

    @Test
    void reportMessageRejectsMissingReason() throws Exception {
        mockMvc.perform(post("/api/chat-rooms/10/messages/100/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"detail\":\"신고 설명\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(reportService, never()).report(
                any(Long.class),
                any(Long.class),
                any(Long.class),
                any(MessageReportRequest.class)
        );
    }

    @Test
    void reportMessageRejectsDetailLongerThanFiveHundredCharacters()
            throws Exception {
        String detail = "a".repeat(501);

        mockMvc.perform(post("/api/chat-rooms/10/messages/100/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reason": "OTHER",
                                  "detail": "%s"
                                }
                                """.formatted(detail)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        verify(reportService, never()).report(
                any(Long.class),
                any(Long.class),
                any(Long.class),
                any(MessageReportRequest.class)
        );
    }

    @Test
    void reportMessageAcceptsBlankDetail() throws Exception {
        mockMvc.perform(post("/api/chat-rooms/10/messages/100/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reason": "OTHER",
                                  "detail": "   "
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true));

        verify(reportService).report(
                1L,
                10L,
                100L,
                new MessageReportRequest(
                        MessageReportReason.OTHER,
                        "   "
                )
        );
    }

    private HandlerMethodArgumentResolver authenticationPrincipalResolver(
            AccessTokenClaims claims
    ) {
        return new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(
                        AuthenticationPrincipal.class
                );
            }

            @Override
            public Object resolveArgument(
                    MethodParameter parameter,
                    ModelAndViewContainer mavContainer,
                    NativeWebRequest webRequest,
                    WebDataBinderFactory binderFactory
            ) {
                return claims;
            }
        };
    }

    private AccessTokenClaims claims() {
        return new AccessTokenClaims(
                1L,
                "token-id",
                "session-id",
                false,
                Instant.now(),
                Instant.now().plusSeconds(600)
        );
    }
}
