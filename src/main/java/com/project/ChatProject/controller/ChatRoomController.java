package com.project.ChatProject.controller;

import com.project.ChatProject.dto.event.ChatMessageEvent;
import com.project.ChatProject.dto.event.ChatRoomEvent;
import com.project.ChatProject.dto.request.*;
import com.project.ChatProject.dto.response.*;
import com.project.ChatProject.dto.result.ChatRoomNameUpdateResult;
import com.project.ChatProject.jwt.AccessTokenClaims;
import com.project.ChatProject.publisher.ChatEventPublisher;
import com.project.ChatProject.service.ChatMessageService;
import com.project.ChatProject.service.ChatRoomInviteService;
import com.project.ChatProject.service.ChatRoomService;
import com.project.ChatProject.service.ReportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/chat-rooms")
@RequiredArgsConstructor
public class ChatRoomController {

    private final SimpMessagingTemplate template;
    private final ChatRoomService chatRoomService;
    private final ChatMessageService chatMessageService;
    private final ChatRoomInviteService chatRoomInviteService;
    private final ReportService reportService;
    private final ChatEventPublisher publisher;

    @PostMapping
    public ResponseEntity<ApiResponse<ChatRoomCreateResponse>> create(
            @RequestBody @Valid ChatRoomCreateRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatRoomCreateResponse response
                = chatRoomService.create(memberId, request.name());

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(response));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<ChatRoomsResponse>>> getChatRooms(
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        List<ChatRoomsResponse> response
                = chatRoomService.getChatRooms(memberId);

        return ResponseEntity
                .ok()
                .body(ApiResponse.success(response));
    }

    @GetMapping("/{roomId}")
    public ResponseEntity<ApiResponse<ChatRoomResponse>> getChatRoom(
            @PathVariable Long roomId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatRoomResponse response =
                chatRoomService.getChatRoom(roomId, memberId);

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @GetMapping("/available")
    public ResponseEntity<ApiResponse<List<GroupChatRoomResponse>>> getGroupChatRooms(
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        List<GroupChatRoomResponse> response
                = chatRoomService.getGroupChatRooms(memberId);

        return ResponseEntity
                .ok()
                .body(ApiResponse.success(response));
    }

    @PostMapping("/{roomId}/members")
    public ResponseEntity<ApiResponse<Void>> join(
            @AuthenticationPrincipal AccessTokenClaims claims,
            @PathVariable Long roomId
    ) {
        Long memberId = claims.memberId();
        ChatMessageEvent response =
                chatRoomService.join(memberId, roomId);

        publisher.publishMessage(
                response,
                memberId
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @GetMapping("/{roomId}/messages")
    public ResponseEntity<ApiResponse<CursorPageResponse<ChatMessageResponse>>> getMessages(
            @PathVariable Long roomId,
            @RequestParam(required = false) Long beforeMessageId,
            @RequestParam(defaultValue = "30") @Min(1) @Max(60) int size,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {

        Long memberId = claims.memberId();
        CursorPageResponse<ChatMessageResponse> response =
                chatRoomService.getMessages(
                        roomId,
                        beforeMessageId,
                        memberId,
                        size
                );

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @DeleteMapping("/{roomId}/members")
    public ResponseEntity<ApiResponse<Void>> leave(
            @PathVariable Long roomId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        chatRoomService.leave(roomId, memberId)
                .ifPresent(event ->
                        publisher.publishMessage(
                                event,
                                memberId
                        )
                );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @GetMapping("/{roomId}/members")
    public ResponseEntity<ApiResponse<List<ChatRoomMemberResponse>>> getMembers(
            @PathVariable Long roomId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        List<ChatRoomMemberResponse> response
                = chatRoomService.getMembers(roomId, memberId);

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @PatchMapping("/{roomId}/owner")
    public ResponseEntity<ApiResponse<Void>> transferOwnership(
            @PathVariable Long roomId,
            @RequestBody @Valid ChatRoomOwnerTransferRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatMessageEvent messageEvent
                = chatRoomService.transferOwnership(
                        roomId,
                        memberId,
                        request.newOwnerMemberId()
                );

        publisher.publishMessage(
                messageEvent,
                request.newOwnerMemberId()
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @PatchMapping("/{roomId}/read-position")
    public ResponseEntity<ApiResponse<Void>> updateReadPosition(
            @PathVariable Long roomId,
            @RequestBody @Valid ChatRoomReadPositionRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        chatRoomService.updateReadPosition(
                roomId,
                memberId,
                request.lastReadMessageId()
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @DeleteMapping("/{roomId}/messages/{messageId}")
    public ResponseEntity<ApiResponse<Void>> deleteMessage(
            @PathVariable Long roomId,
            @PathVariable Long messageId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatMessageEvent messageEvent =
                chatRoomService.deleteMessage(
                        roomId,
                        messageId,
                        memberId
                );

        publisher.publishMessage(
                messageEvent,
                memberId
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @PatchMapping("/{roomId}/messages/{messageId}")
    public ResponseEntity<ApiResponse<Void>> editMessage(
            @PathVariable Long roomId,
            @PathVariable Long messageId,
            @RequestBody @Valid ChatMessageEditRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatMessageEvent messageEvent =
                chatRoomService.editMessage(
                        roomId,
                        messageId,
                        memberId,
                        request.content()
                );

        publisher.publishMessage(
                messageEvent,
                memberId
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @PatchMapping("/{roomId}")
    public ResponseEntity<ApiResponse<Void>> updateChatRoomName(
            @PathVariable Long roomId,
            @RequestBody @Valid ChatRoomNameUpdateRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatRoomNameUpdateResult result = chatRoomService
                .updateChatRoomName(
                        roomId,
                        memberId,
                        request.name()
                );

        publisher.publishChatRoomEvent(result.chatRoomEvent());

        publisher.publishMessage(
                result.chatMessageEvent(),
                memberId
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @DeleteMapping("/{roomId}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable Long roomId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatRoomEvent event
                = chatRoomService.delete(roomId, memberId);

        publisher.publishChatRoomEvent(event);

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @GetMapping("/{roomId}/messages/search")
    public ResponseEntity<ApiResponse<CursorPageResponse<ChatMessageResponse>>> searchMessages(
            @PathVariable Long roomId,
            @RequestParam @NotBlank @Size(max = 100) String keyword,
            @RequestParam(defaultValue = "30") @Min(1) @Max(60) int size,
            @RequestParam(required = false) Long beforeMessageId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        CursorPageResponse<ChatMessageResponse> response =
                chatMessageService.searchMessages(
                        memberId,
                        roomId,
                        keyword,
                        size,
                        beforeMessageId
                );

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @PostMapping("/{roomId}/invite-links")
    public ResponseEntity<ApiResponse<ChatRoomInviteLinkResponse>> createInviteLink(
            @PathVariable Long roomId,
            @RequestBody @Valid ChatRoomInviteLinkRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims

    ) {
        Long memberId = claims.memberId();
        ChatRoomInviteLinkResponse response =
                chatRoomInviteService.createInviteLink(
                        roomId,
                        memberId,
                        request.expiration()
                );

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @GetMapping("/{roomId}/invite-links")
    public ResponseEntity<ApiResponse<ChatRoomInviteLinkResponse>> getLink(
            @PathVariable Long roomId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatRoomInviteLinkResponse response
                = chatRoomInviteService.getLink(roomId, memberId);

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @PostMapping("/invite-links/{token}/join")
    public ResponseEntity<ApiResponse<Long>> joinInviteLink(
            @PathVariable String token,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {

        Long memberId = claims.memberId();
        ChatMessageEvent event
                = chatRoomInviteService.joinInviteLink(token, memberId);

        publisher.publishMessage(
                event,
                memberId
        );

        return ResponseEntity
                .ok(ApiResponse.success(event.message().roomId()));
    }

    @DeleteMapping("/{roomId}/invite-links")
    public ResponseEntity<ApiResponse<Void>> deleteInviteLink(
            @PathVariable Long roomId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {

        Long memberId = claims.memberId();
        chatRoomInviteService.deleteInviteLink(roomId, memberId);

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }

    @PostMapping("/{roomId}/invite-links/reissue")
    public ResponseEntity<ApiResponse<ChatRoomInviteLinkResponse>> reissueInviteLink(
            @PathVariable Long roomId,
            @RequestBody @Valid ChatRoomInviteLinkRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        ChatRoomInviteLinkResponse response
                = chatRoomInviteService.reissueInviteLink(
                        roomId,
                        memberId,
                        request.expiration()
                );

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @GetMapping("/direct")
    public ResponseEntity<ApiResponse<DirectChatRoomResponse>> findDirectChatRoom(
            @RequestParam @NotNull Long targetMemberId,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        DirectChatRoomResponse response =
                chatRoomService.findDirectChatRoom(memberId, targetMemberId);

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }


    @PostMapping("/direct/message")
    public ResponseEntity<ApiResponse<DirectChatResponse>> sendDirectMessage(
            @RequestBody @Valid DirectChatRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        DirectChatResponse response = chatRoomService.sendDirectMessage(
                memberId,
                request.targetMemberId(),
                request.content()
        );

        template.convertAndSendToUser(
                request.targetMemberId().toString(),
                "/queue/direct-messages",
                response
        );

        return ResponseEntity
                .ok(ApiResponse.success(response));
    }

    @PostMapping("/{roomId}/messages/{messageId}/reports")
    public ResponseEntity<ApiResponse<Void>> reportMessage(
            @PathVariable Long roomId,
            @PathVariable Long messageId,
            @RequestBody @Valid MessageReportRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        reportService.report(
                claims.memberId(),
                roomId,
                messageId,
                request
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(ApiResponse.success(null));
    }

    @PatchMapping("/{roomId}/notification-settings")
    public ResponseEntity<ApiResponse<Void>> muteSetting(
            @PathVariable Long roomId,
            @RequestBody @Valid MuteRequest request,
            @AuthenticationPrincipal AccessTokenClaims claims
    ) {
        Long memberId = claims.memberId();
        chatRoomService.muteSetting(
                roomId,
                request,
                memberId
        );

        return ResponseEntity
                .ok(ApiResponse.success(null));
    }
}
