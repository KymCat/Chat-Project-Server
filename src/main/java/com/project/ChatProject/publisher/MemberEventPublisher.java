package com.project.ChatProject.publisher;

import com.project.ChatProject.dto.event.MemberEvent;
import com.project.ChatProject.dto.event.ProfileImageChangedEvent;
import com.project.ChatProject.repository.ChatRoomMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

@Component
@RequiredArgsConstructor
public class MemberEventPublisher {

    private static final String MEMBER_VISIBILITY_DESTINATION =
            "/queue/member-visibility";
    private static final String PROFILE_IMAGE_DESTINATION =
            "/queue/profile-image-changed";

    private final SimpMessagingTemplate messagingTemplate;
    private final ChatRoomMemberRepository chatRoomMemberRepository;

    public void publishHiddenEvent(
            MemberEvent event,
            Long targetMemberId
    ) {

        messagingTemplate.convertAndSendToUser(
                targetMemberId.toString(),
                MEMBER_VISIBILITY_DESTINATION,
                event
        );
    }

    @TransactionalEventListener
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
    public void publishProfileImageChanged(ProfileImageChangedEvent event) {
        sendProfileImageChanged(event.memberId(), event);

        List<Long> recipientIds =
                chatRoomMemberRepository.findProfileImageChangeRecipientIds(event.memberId());
        for (Long recipientId : recipientIds) {
            sendProfileImageChanged(recipientId, event);
        }
    }

    private void sendProfileImageChanged(Long memberId, ProfileImageChangedEvent event) {
        messagingTemplate.convertAndSendToUser(
                memberId.toString(),
                PROFILE_IMAGE_DESTINATION,
                event
        );
    }
}
