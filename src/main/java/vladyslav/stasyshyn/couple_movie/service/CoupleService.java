package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.entity.CoupleRequest;
import vladyslav.stasyshyn.couple_movie.entity.User;
import vladyslav.stasyshyn.couple_movie.exception.BadRequestException;
import vladyslav.stasyshyn.couple_movie.exception.ConflictException;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.model.RequestStatus;
import vladyslav.stasyshyn.couple_movie.push.PushCategory;
import vladyslav.stasyshyn.couple_movie.push.PushNotifier;
import vladyslav.stasyshyn.couple_movie.repository.CoupleRequestRepository;
import vladyslav.stasyshyn.couple_movie.repository.UserRepository;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoupleService {

    private final CoupleRequestRepository coupleRequestRepository;
    private final UserRepository userRepository;
    private final PushNotifier push;

    @Transactional
    public CoupleRequest sendInvite(User sender, String receiverUsername) {
        if (sender.getPartnerId() != null) {
            throw new ConflictException("ALREADY_HAS_PARTNER", "You already have a partner.");
        }
        if (sender.getDisplayUsername() != null && sender.getDisplayUsername().equals(receiverUsername)) {
            throw new BadRequestException("CANNOT_INVITE_SELF", "You cannot invite yourself.");
        }

        User receiver = userRepository.findByDisplayUsername(receiverUsername)
                .orElseThrow(
                        () -> new ResourceNotFoundException("User not found."));

        if (receiver.getPartnerId() != null) {
            throw new ConflictException("PARTNER_TAKEN", "This user already has a partner.");
        }

        Optional<CoupleRequest> existingRequest = coupleRequestRepository
                .findBySenderAndReceiverEmailAndStatus(sender, receiver.getEmail(), RequestStatus.PENDING);

        if (existingRequest.isPresent()) {
            return existingRequest.get();
        }

        CoupleRequest request = CoupleRequest.builder()
                .sender(sender)
                .receiverEmail(receiver.getEmail())
                .status(RequestStatus.PENDING)
                .build();

        return coupleRequestRepository.save(Objects.requireNonNull(request));
    }

    @Transactional
    public void acceptInvite(User receiver, Long requestId) {
        // IMP-08 (D-11): lock both users (lower id first, no deadlock) before reading anything else, then
        // re-check that both are still single, so parallel accepts cannot link anyone to two partners.
        // The unique index on users.partner_id (V4) is the database backstop.
        Long senderId = coupleRequestRepository.findSenderIdByIdAndReceiverEmail(requestId, receiver.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        User first = userRepository.findByIdForUpdate(Math.min(senderId, receiver.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        User second = userRepository.findByIdForUpdate(Math.max(senderId, receiver.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));

        CoupleRequest request = coupleRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        if (!request.getReceiverEmail().equals(receiver.getEmail())) {
            throw new ResourceNotFoundException("Request not found");
        }
        if (request.getStatus() != RequestStatus.PENDING) {
            throw new ConflictException("This invitation is no longer pending.");
        }
        if (first.getId().equals(second.getId())) {
            throw new BadRequestException("You cannot accept your own invitation.");
        }
        if (first.getPartnerId() != null || second.getPartnerId() != null) {
            throw new ConflictException("One of you already has a partner, so this invitation can no longer be accepted.");
        }

        first.setPartnerId(second.getId());
        second.setPartnerId(first.getId());
        request.setStatus(RequestStatus.ACCEPTED);
        userRepository.flush();
        // F-05: the one who sent the request learns it was accepted.
        User sender = first.getId().equals(senderId) ? first : second;
        User accepter = sender == first ? second : first;
        notifyLinked(sender, accepter);

        // Both are now linked: every other pending invitation from or to either of them is void.
        for (User linked : List.of(first, second)) {
            coupleRequestRepository.findByUserAndStatus(linked.getId(), linked.getEmail(), RequestStatus.PENDING)
                    .forEach(other -> other.setStatus(RequestStatus.REJECTED));
        }
    }

    /**
     * F-01: links two users who accepted each other through an invite link, only when both are still single (the
     * one-partner rule). Same locking as {@link #acceptInvite}. Returns true when they are now partners.
     */
    @Transactional
    public boolean linkIfBothSingle(Long a, Long b) {
        if (a == null || b == null || a.equals(b)) {
            return false;
        }
        User first = userRepository.findByIdForUpdate(Math.min(a, b)).orElse(null);
        User second = userRepository.findByIdForUpdate(Math.max(a, b)).orElse(null);
        if (first == null || second == null) {
            return false;
        }
        if (first.getPartnerId() != null || second.getPartnerId() != null) {
            return first.getId().equals(second.getPartnerId()) && second.getId().equals(first.getPartnerId());
        }
        first.setPartnerId(second.getId());
        second.setPartnerId(first.getId());
        userRepository.flush();
        // F-05: the inviter (a) learns they now have a partner; b just did it on screen.
        User inviter = first.getId().equals(a) ? first : second;
        notifyLinked(inviter, inviter == first ? second : first);
        for (User linked : List.of(first, second)) {
            coupleRequestRepository.findByUserAndStatus(linked.getId(), linked.getEmail(), RequestStatus.PENDING)
                    .forEach(other -> other.setStatus(RequestStatus.REJECTED));
        }
        return true;
    }

    private void notifyLinked(User to, User partner) {
        String name = partner.getFirstName() != null && !partner.getFirstName().isBlank()
                ? partner.getFirstName() : partner.getDisplayUsername();
        push.notify(to.getId(), PushCategory.PARTNER_LINKED, Map.of("name", name == null ? "" : name), "/Couple", null);
    }

    @Transactional
    public void rejectInvite(User receiver, Long requestId) {
        CoupleRequest request = coupleRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));

        if (!request.getReceiverEmail().equals(receiver.getEmail())) {
            throw new ResourceNotFoundException("Request not found");
        }

        request.setStatus(RequestStatus.REJECTED);
        coupleRequestRepository.save(request);
    }

    public List<CoupleRequest> getReceivedInvites(User user) {
        return coupleRequestRepository.findByReceiverEmailAndStatus(user.getEmail(), RequestStatus.PENDING);
    }

    public Optional<User> getPartner(User user) {
        if (user.getPartnerId() == null) {
            return Optional.empty();
        }
        return userRepository.findById(user.getPartnerId());
    }

    @Transactional
    public void breakCouple(User user) {
        if (user.getPartnerId() == null) {
            throw new ConflictException("You don't have a partner to unlink.");
        }

        // IMP-08 (D-11): lock both rows in id order and change only the locked, current entities.
        Long partnerId = user.getPartnerId();
        User first = userRepository.findByIdForUpdate(Math.min(user.getId(), partnerId))
                .orElseThrow(() -> new ResourceNotFoundException("Partner not found."));
        User second = userRepository.findByIdForUpdate(Math.max(user.getId(), partnerId))
                .orElseThrow(() -> new ResourceNotFoundException("Partner not found."));
        User me = first.getId().equals(user.getId()) ? first : second;
        if (!partnerId.equals(me.getPartnerId())) {
            throw new ConflictException("Your couple link has changed. Please reload and try again.");
        }
        first.setPartnerId(null);
        second.setPartnerId(null);

        coupleRequestRepository.findByUserAndStatus(user.getId(), user.getEmail(), RequestStatus.ACCEPTED)
                .forEach(req -> {
                    req.setStatus(RequestStatus.BROKEN);
                    coupleRequestRepository.save(req);
                });
    }
}
