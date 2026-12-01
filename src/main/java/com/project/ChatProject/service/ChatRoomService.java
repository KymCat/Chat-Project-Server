package com.project.ChatProject.service;

import com.project.ChatProject.dto.event.ChatMessageEvent;
import com.project.ChatProject.dto.event.ChatRoomEvent;
import com.project.ChatProject.dto.projection.ChatRoomUnreadCountProjection;
import com.project.ChatProject.dto.projection.DirectChatRoomDisplayNameProjection;
import com.project.ChatProject.dto.request.MuteRequest;
import com.project.ChatProject.dto.response.*;
import com.project.ChatProject.dto.result.ChatRoomNameUpdateResult;
import com.project.ChatProject.entity.*;
import com.project.ChatProject.entity.enums.*;
import com.project.ChatProject.exception.CustomException;
import com.project.ChatProject.exception.ErrorCode;
import com.project.ChatProject.invite.ChatRoomInviteLinkRepository;
import com.project.ChatProject.repository.*;
import com.project.ChatProject.service.support.ChatRoomParticipationContext;
import com.project.ChatProject.service.support.ParticipationLockMode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatRoomService {

    private final ChatRoomParticipationService participation;
    private final ChatRoomRepository chatRoomRepository;
    private final ChatRoomMemberRepository chatRoomMemberRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ChatRoomInviteLinkRepository inviteLinkRepository;
    private final StorageDeletionTaskRepository deletionTaskRepository;
    private final FriendshipRepository friendshipRepository;
    private final MemberBlockRepository memberBlockRepository;

    @Transactional
    public ChatRoomCreateResponse create(Long memberId, String name) {
        Member member = participation.requireActiveMember(memberId);

        ChatRoom chatRoom = ChatRoom.createGroup(name);
        ChatRoomMember chatRoomMember = ChatRoomMember.create(chatRoom, member);

        chatRoomRepository.save(chatRoom);
        chatRoomMemberRepository.save(chatRoomMember);

        return new ChatRoomCreateResponse(
                chatRoom.getId(),
                chatRoom.getType(),
                chatRoom.getName()
        );
    }

    @Transactional(readOnly = true)
    public List<ChatRoomsResponse> getChatRooms(Long memberId) {
        Member member = participation.requireActiveMember(memberId);

        List<ChatRoomMember> chatRoomMembers =
                chatRoomMemberRepository
                        .findAllActiveByMemberId(member.getId());

        Map<Long, Long> unreadCountByRoomId =
                chatRoomMemberRepository.findUnreadCountsByMemberId(memberId)
                        .stream()
                        .collect(Collectors.toMap(
                                ChatRoomUnreadCountProjection::getRoomId,
                                ChatRoomUnreadCountProjection::getUnreadCount
                        ));

        List<Long> roomIds = chatRoomMembers.stream()
                .filter(chatRoomMember ->
                        chatRoomMember.getChatRoom().getType() == ChatRoomType.DIRECT)
                .map(chatRoomMember -> chatRoomMember.getChatRoom().getId())
                .toList();

        Map<Long, String> displayNameByRoomId =
                roomIds.isEmpty()
                    ? Map.of()
                    : chatRoomMemberRepository
                        .findDirectChatRoomTargetMemberName(
                                roomIds,
                                memberId,
                                ChatRoomType.DIRECT
                        )
                        .stream()
                        .collect(Collectors.toMap(
                                DirectChatRoomDisplayNameProjection::getRoomId,
                                projection -> resolveDirectDisplayName(
                                        projection.getNickname(),
                                        projection.getStatus()
                                )
                        ));

        return chatRoomMembers.stream()
                .map(chatRoomMember -> {
                    Long roomId = chatRoomMember.getChatRoom().getId();

                    long unreadCount =
                            unreadCountByRoomId.getOrDefault(roomId, 0L);

                    if (chatRoomMember.getChatRoom().getType() == ChatRoomType.GROUP) {
                        return ChatRoomsResponse.of(chatRoomMember, unreadCount);
                    }

                    String displayName =
                            displayNameByRoomId.getOrDefault(roomId, "알수없는 채팅방");

                    return ChatRoomsResponse.ofDirect(
                            chatRoomMember,
                            unreadCount,
                            displayName
                    );
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<GroupChatRoomResponse> getGroupChatRooms(Long memberId) {
        Member member = participation.requireActiveMember(memberId);

        List<ChatRoom> lists =
                chatRoomRepository.findAllGroupChatRoom(
                        memberId,
                        ChatRoomType.GROUP
                );

        return lists.stream()
                .map(GroupChatRoomResponse::of)
                .toList();
    }

    @Transactional
    public ChatMessageEvent join(Long memberId, Long roomId) {
        Member member = participation.requireActiveMember(memberId);

        ChatRoom chatRoom = participation.requireJoinableChatRoom(roomId);

        Optional<ChatRoomMember> existingMember =
                chatRoomMemberRepository.findByChatRoomIdAndMemberId(
                        chatRoom.getId(),
                        memberId
                );

        if (existingMember.isEmpty()) {
            ChatRoomMember newMember
                    = ChatRoomMember.createMember(chatRoom, member);
            chatRoomMemberRepository.save(newMember);
        } else
            rejoin(existingMember.get());

        ChatMessage enterMessage =
                ChatMessage.createSystem(
                        chatRoom,
                        member,
                        member.getNickname() + "님이 입장하였습니다."
                );
        chatMessageRepository.save(enterMessage);
        chatRoom.updateLastMessageAt(enterMessage.getCreatedAt());

        return ChatMessageEvent
                .created(ChatMessageResponse.from(enterMessage));
    }

    @Transactional(readOnly = true)
    public CursorPageResponse<ChatMessageResponse> getMessages(
            Long roomId,
            Long beforeMessageId,
            Long memberId,
            int size
    )
    {
        ChatRoomParticipationContext context = participation
                .requireConversationParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.NONE
                );

        ChatRoom chatRoom = context.chatRoom();
        ChatRoomMember chatRoomMember = context.chatRoomMember();

        List<ChatMessage> messages = findMessages(
                chatRoom.getId(),
                beforeMessageId,
                chatRoomMember.getJoinedAt(),
                memberId,
                size
        );

        boolean hasNext = messages.size() > size;
        if (hasNext) {
            messages = new ArrayList<>(messages.subList(0, size));
        }

        Long nextCursor = hasNext && !messages.isEmpty()
                ? messages.get(messages.size() - 1).getId()
                : null;

        List<ChatMessage> orderedMessages  = new ArrayList<>(messages);
        Collections.reverse(orderedMessages);

        List<ChatMessageResponse> content = orderedMessages.stream()
                .map(ChatMessageResponse::from)
                .toList();

        return CursorPageResponse.of(
                content,
                nextCursor,
                hasNext
        );
    }

    @Transactional
    public Optional<ChatMessageEvent> leave(
            Long roomId,
            Long memberId
    ) {
        ChatRoomParticipationContext context = participation
                .requireConversationParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.CHAT_ROOM_AND_MEMBER
                );

        ChatRoom chatRoom = context.chatRoom();
        Member member = context.member();
        ChatRoomMember chatRoomMember = context.chatRoomMember();

        if (chatRoom.getType() == ChatRoomType.DIRECT) {
            chatRoomMember.leave();
            return Optional.empty();
        }

        if (chatRoomMember.getRole() == ChatRoomMemberRole.OWNER) {
            throw new CustomException(
                    ErrorCode.CHAT_ROOM_OWNER_TRANSFER_REQUIRED
            );
        }

        chatRoomMember.leave();

        ChatMessage leaveMessage = ChatMessage.createSystem(
                chatRoom,
                member,
                member.getNickname() + "님이 퇴장하였습니다."
        );

        chatMessageRepository.save(leaveMessage);
        chatRoom.updateLastMessageAt(leaveMessage.getCreatedAt());

        return Optional.of(
                ChatMessageEvent.created(
                        ChatMessageResponse.from(leaveMessage)
                )
        );
    }

    @Transactional(readOnly = true)
    public List<ChatRoomMemberResponse> getMembers(
            Long roomId,
            Long memberId
    )
    {
        ChatRoomParticipationContext context = participation
                .requireParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.NONE
                );

        List<ChatRoomMember> chatRoomMembers = chatRoomMemberRepository
                .findAllParticipatingByChatRoomId(
                        context.chatRoom().getId(),
                        memberId
                );

        return chatRoomMembers.stream()
                .map(ChatRoomMemberResponse::from)
                .toList();
    }

    @Transactional
    public ChatMessageEvent transferOwnership(
            Long roomId,
            Long memberId,
            Long newOwnerMemberId
    ) {
        if (memberId.equals(newOwnerMemberId))
            throw new CustomException(
                    ErrorCode.INVALID_OWNER_TRANSFER_TARGET
            );

        ChatRoomParticipationContext myContext = participation
                .requireParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.CHAT_ROOM_AND_MEMBER
                );

        if (myContext.chatRoomMember().getRole()
                != ChatRoomMemberRole.OWNER) {
            throw new CustomException(
                    ErrorCode.CHAT_ROOM_OWNER_REQUIRED
            );
        }

        ChatRoomParticipationContext newOwnerContext = participation
                .requireParticipation(
                        roomId,
                        newOwnerMemberId,
                        ParticipationLockMode.CHAT_ROOM_MEMBER
                );

        // 방장 위임
        myContext.chatRoomMember()
                .transferOwnershipTo(newOwnerContext.chatRoomMember());

        // 시스템 메세지 작성
        ChatMessage newOwnerMessage
                = ChatMessage.createSystem(
                        myContext.chatRoom(),
                        newOwnerContext.member(),
                        newOwnerContext.member().getNickname()
                                + "님이 방장으로 위임되셨습니다."
        );

        chatMessageRepository.save(newOwnerMessage);
        myContext.chatRoom()
                .updateLastMessageAt(newOwnerMessage.getCreatedAt());

        return ChatMessageEvent
                .created(ChatMessageResponse.from(newOwnerMessage));

    }

    @Transactional
    public void updateReadPosition(
            Long roomId,
            Long memberId,
            Long lastReadMessageId
    )
    {
        ChatRoomParticipationContext context = participation
                .requireConversationParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.CHAT_ROOM_MEMBER
                );

        ChatRoomMember chatRoomMember = context.chatRoomMember();

        ChatMessage requestedLastMessage = chatMessageRepository
                .findVisibleByIdAndChatRoomId(
                        lastReadMessageId,
                        roomId,
                        memberId
                )
                .orElseThrow(() ->
                        new CustomException(
                                ErrorCode.CHAT_MESSAGE_NOT_FOUND
                        )
                );

        // joinedAt 이후가 아니면 예외
        if (requestedLastMessage.getCreatedAt()
                .isBefore(chatRoomMember.getJoinedAt()))
        {
            throw new CustomException(ErrorCode.CHAT_MESSAGE_NOT_FOUND);
        }

        ChatMessage currentLastMessage = chatRoomMember.getLastReadMessage();

        // 기존 읽음 위치와 같거나 이전 메세지라면 변경하지 않음
        if (currentLastMessage != null
                && !isAfter(
                        requestedLastMessage,
                        currentLastMessage
                )
        ) {
            return;
        }

        chatRoomMember.updateLastReadMessage(requestedLastMessage);
    }

    @Transactional
    public ChatMessageEvent deleteMessage(
            Long roomId,
            Long messageId,
            Long memberId
    ) {
        ChatRoomParticipationContext context = participation
                .requireConversationParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.NONE
                );

        ChatMessage message
                = findChatMessageForUpdate(messageId, roomId);

        // 시스템 메세지인 경우, 삭제 불가
        if (message.getType() == ChatMessageType.SYSTEM) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_TYPE_DELETE_NOT_ALLOWED
            );
        }

        // 참가 이전 메세지 삭제 불가
        if (message.getCreatedAt()
                .isBefore(context.chatRoomMember().getJoinedAt())) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_NOT_FOUND
            );
        }

        // 다른 유저의 메세지 삭제 불가
        Long contextMemberId = context.member().getId();
        Long messageSenderId = message.getSender().getId();
        if (!contextMemberId.equals(messageSenderId)) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_DELETE_FORBIDDEN
            );
        }

        if (message.getDeletedAt() == null) {
            Attachment attachment = message.getAttachment();

            message.deleteMessage();

            if (attachment != null) {
                attachment.delete();
                String storageKey = attachment.getStorageKey();

                StorageDeletionTask task =
                        StorageDeletionTask.create(storageKey);

                deletionTaskRepository.save(task);
            }
        }

        ChatMessageResponse response =
                ChatMessageResponse.from(message);

        return ChatMessageEvent.deleted(response);
    }

    @Transactional
    public ChatMessageEvent editMessage(
            Long roomId,
            Long messageId,
            Long memberId,
            String content
    )
    {
        ChatRoomParticipationContext context = participation
                .requireConversationParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.NONE
                );

        ChatMessage message
                = findChatMessageForUpdate(messageId, roomId);

        // 일반 메세지가 아닌 경우, 수정 불가
        if (message.getType() != ChatMessageType.TEXT) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_TYPE_EDIT_NOT_ALLOWED
            );
        }

        // 삭제된 메세지는 수정 불가
        if (message.getDeletedAt() != null) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_NOT_FOUND
            );
        }

        // 참가 이전 메세지 수정 불가
        if (message.getCreatedAt()
                .isBefore(context.chatRoomMember().getJoinedAt())) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_NOT_FOUND
            );
        }

        // 다른 유저의 메세지 수정 불가
        Long contextMemberId = context.member().getId();
        Long messageSenderId = message.getSender().getId();
        if (!contextMemberId.equals(messageSenderId)) {
            throw new CustomException(
                    ErrorCode.CHAT_MESSAGE_EDIT_FORBIDDEN
            );
        }

        message.editMessage(content);
        ChatMessageResponse response =
                ChatMessageResponse.from(message);

        return ChatMessageEvent.updated(response);
    }

    @Transactional
    public ChatRoomNameUpdateResult updateChatRoomName(
            Long roomId,
            Long memberId,
            String updateName
    )
    {
        ChatRoomParticipationContext context = participation
                .requireParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.CHAT_ROOM
                );

        ChatRoomMemberRole role = context.chatRoomMember().getRole();
        if (!role.equals(ChatRoomMemberRole.OWNER)) {
            throw new CustomException(
                    ErrorCode.CHAT_ROOM_OWNER_REQUIRED
            );
        }

        context.chatRoom().updateName(updateName);

        ChatMessage systemMessage = ChatMessage.createSystem(
                context.chatRoom(),
                context.member(),
                context.member().getNickname()
                        + "님이 채팅방 이름을 '"
                        + updateName
                        + "'(으)로 변경했습니다."
        );
        chatMessageRepository.save(systemMessage);
        context.chatRoom().updateLastMessageAt(systemMessage.getCreatedAt());

        return new ChatRoomNameUpdateResult(
                ChatRoomEvent.updated(roomId, updateName),
                ChatMessageEvent.created(
                        ChatMessageResponse.from(systemMessage)
                )
        );
    }

    @Transactional
    public ChatRoomEvent delete(Long roomId, Long memberId) {
        ChatRoomParticipationContext context = participation
                .requireParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.CHAT_ROOM
                );

        if (!context.chatRoomMember().getRole()
                .equals(ChatRoomMemberRole.OWNER))
        {
            throw new CustomException(
                    ErrorCode.CHAT_ROOM_OWNER_REQUIRED
            );
        }

        String roomName = context.chatRoom().getName();
        context.chatRoom().delete();
        inviteLinkRepository.deleteByRoomId(roomId); // 초대링크삭제

        return ChatRoomEvent.deleted(roomId, roomName);
    }

    @Transactional(readOnly = true)
    public DirectChatRoomResponse findDirectChatRoom(
            Long memberId,
            Long targetMemberId
    ) {
        participation.requireActiveMember(memberId);

        String directKey = createDirectKey(
                memberId,
                targetMemberId
        );

        if (memberBlockRepository
                .existsByBlockerIdAndBlockedId(targetMemberId, memberId)) {
            throw new CustomException(
                    ErrorCode.MEMBER_PROFILE_ACCESS_FORBIDDEN
            );
        }

        Optional<ChatRoom> existingRoom = chatRoomRepository
                .findByDirectKey(directKey);

        if (existingRoom.isPresent()) {
            ChatRoomParticipationContext context = participation
                    .requireDirectMembership(
                            existingRoom.get().getId(),
                            memberId,
                            ParticipationLockMode.NONE
                    );

            if (!context.chatRoomMember().isParticipating()) {
                return DirectChatRoomResponse.notFound();
            }

            return DirectChatRoomResponse.found(
                    context.chatRoom().getId()
            );
        }

        return DirectChatRoomResponse.notFound();
    }

    @Transactional
    public DirectChatResponse sendDirectMessage(
            Long memberId,
            Long targetMemberId,
            String content
    ) {

        String directKey = createDirectKey(
                memberId,
                targetMemberId
        );

        // 친구 관계 row Lock
        friendshipRepository
                .findByMemberIdAndTargetMemberIdForUpdate(
                        memberId,
                        targetMemberId,
                        FriendshipStatus.ACCEPTED
                )
                .orElseThrow(() ->
                        new CustomException(
                                ErrorCode.FRIEND_RELATION_NOT_FOUND
                        )
                );

        Optional<ChatRoom> existingRoom = chatRoomRepository
                .findByDirectKey(directKey);

        // DIRECT 채팅방 존재할 경우
        if (existingRoom.isPresent()) {
            return existingRoomResponse(
                    existingRoom.get(),
                    memberId,
                    targetMemberId,
                    content
            );
        }

        // DIRECT 채팅방 생성
        ChatRoom directRoom = ChatRoom.createDirect(directKey);

        ChatRoomMember myChatRoomMember = validateAndCreateMember(
                directRoom,
                memberId
        );

        ChatRoomMember targetChatRoomMember = validateAndCreateMember(
                directRoom,
                targetMemberId
        );

        ChatMessage message = ChatMessage.createText(
                directRoom,
                myChatRoomMember.getMember(),
                content.strip()
        );

        chatRoomRepository.save(directRoom);
        chatRoomMemberRepository.save(myChatRoomMember);
        chatRoomMemberRepository.save(targetChatRoomMember);
        chatMessageRepository.save(message);
        directRoom.updateLastMessageAt(message.getCreatedAt());

        return DirectChatResponse.of(
                directRoom.getId(),
                ChatMessageResponse.from(message)
        );
    }

    @Transactional
    public void muteSetting(
            Long roomId,
            MuteRequest request,
            Long memberId
    ) {

        ChatRoomParticipationContext context = participation
                .requireConversationParticipation(
                        roomId,
                        memberId,
                        ParticipationLockMode.CHAT_ROOM_MEMBER
                );

        context.chatRoomMember().editMuted(request.muted());
    }

    @Transactional(readOnly = true)
    public ChatRoomResponse getChatRoom(
            Long roomId,
            Long memberId
    ) {
        participation.requireActiveMember(memberId);

        ChatRoom chatRoom =
                participation.requireJoinableChatRoom(roomId);

        List<Long> chatRoomMemberIds = chatRoomMemberRepository
                .findRecipientIds(roomId);

        return ChatRoomResponse.create(
                chatRoom,
                chatRoomMemberIds.size()
        );
    }

    // === Private Method ===

    private String resolveDirectDisplayName(
            String nickname,
            MemberStatus status
    ) {
        return switch (status) {
            case ACTIVE -> nickname;
            case SUSPENDED -> "비활성화된 회원";
            case WITHDRAWN -> "탈퇴한 유저";
        };
    }

    private DirectChatResponse existingRoomResponse(
            ChatRoom chatRoom,
            Long senderId,
            Long receiverId,
            String content
    ) {

        ChatRoomParticipationContext senderContext = participation
                .requireDirectMembership(
                        chatRoom.getId(),
                        senderId,
                        ParticipationLockMode.CHAT_ROOM_MEMBER
                );

        if (!senderContext.chatRoomMember().isParticipating()) {
            senderContext.chatRoomMember().rejoin();
        }

        ChatRoomParticipationContext receiverContext = participation
                .requireDirectMembership(
                        chatRoom.getId(),
                        receiverId,
                        ParticipationLockMode.CHAT_ROOM_MEMBER
                );

        if (!receiverContext.chatRoomMember().isParticipating()) {
            receiverContext.chatRoomMember().rejoin();
        }

        ChatMessage message = ChatMessage.createText(
                chatRoom,
                senderContext.member(),
                content.strip()
        );

        chatMessageRepository.save(message);
        chatRoom.updateLastMessageAt(message.getCreatedAt());

        return DirectChatResponse.of(
                chatRoom.getId(),
                ChatMessageResponse.from(message)
        );
    }

    private ChatRoomMember validateAndCreateMember(
            ChatRoom chatRoom,
            Long memberId
    ) {
        Member member = participation.requireActiveMember(memberId);

        return ChatRoomMember.createMember(
                chatRoom,
                member
        );
    }

    /**
     * Direct(1:1) 채팅방을 위한 key 생성
     * @param memberId
     * @param targetMemberId
     * @return 멤버id(min):멤버id(max)
     */
    private String createDirectKey(
            Long memberId,
            Long targetMemberId
    ) {
        long smallerId = Math.min(memberId, targetMemberId);
        long largerId = Math.max(memberId, targetMemberId);

        return smallerId + ":" + largerId;
    }

    /**
     * 읽음 요청된 메세지가 이전에 읽었던 메세지보다 나중에 작성된 메세지인지 검증
     * @param request 읽음 요청된 메세지
     * @param current 실제 내가 읽은 채팅방 마지막 메세지
     * @return
     */
    private boolean isAfter(
            ChatMessage request,
            ChatMessage current
    )
    {
        int createdAtComparison = request.getCreatedAt()
                .compareTo(current.getCreatedAt());

        /*
            1 : request가 나중에 작성된 메세지
            0 : 작성시간이 동일한 메세지
           -1 : current보다 이전에 작성된 메세지
         */
        if (createdAtComparison != 0) {
            return createdAtComparison > 0;
        }

        return request.getId() > current.getId();
    }

    /**
     * 채팅방에서 메세지 조회
     * beforeMessageId의 null에 따라 조회방식을 구분
     *
     * @param chatRoomId
     * @param beforeMessageId
     * @param size
     * @return 조회된 채팅 메세지 반환
     */
    private List<ChatMessage> findMessages(
            Long chatRoomId,
            Long beforeMessageId,
            Instant joinedAt,
            Long memberId,
            int size
    )
    {
        Pageable pageable =
                PageRequest.of(0, size+1);

        Instant beforeCreatedAt = null;
        if (beforeMessageId != null) {
            ChatMessage beforeMessage =
                    chatMessageRepository
                            .findVisibleByIdAndChatRoomId(
                                    beforeMessageId,
                                    chatRoomId,
                                    memberId
                            )
                            .orElseThrow(()->
                                    new CustomException(
                                            ErrorCode.CHAT_MESSAGE_NOT_FOUND
                                    )
                            );
            beforeCreatedAt = beforeMessage.getCreatedAt();
        }

        return beforeMessageId != null
                ? chatMessageRepository.findMessages(
                        chatRoomId,
                        beforeMessageId,
                        beforeCreatedAt,
                        memberId,
                        joinedAt,
                        pageable
                )
                : chatMessageRepository.findLatestMessages(
                        chatRoomId,
                        joinedAt,
                        memberId,
                        pageable
                );
    }

    /**
     * 한번 퇴장했던 채팅방으로 재참여
     * @param chatRoomMember
     */
    private void rejoin(ChatRoomMember chatRoomMember) {
        if (chatRoomMember.isParticipating())
            throw new CustomException(
                    ErrorCode.CHAT_ROOM_ALREADY_JOINED
            );

        chatRoomMember.rejoin();
    }

    /**
     * 채팅 메세지 엔티티 반환 및 ChatMessage row Lock
     * @param messageId
     * @param roomId
     * @return
     */
    private ChatMessage findChatMessageForUpdate(
            Long messageId,
            Long roomId
    ) {
        return chatMessageRepository
                .findByIdAndRoomIdForUpdate(messageId, roomId)
                .orElseThrow(() ->
                        new CustomException(
                                ErrorCode.CHAT_MESSAGE_NOT_FOUND
                        )
                );
    }
}
