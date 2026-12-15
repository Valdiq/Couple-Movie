package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.dto.WatchGroupRequestResponse;
import vladyslav.stasyshyn.couple_movie.dto.WatchGroupResponse;
import vladyslav.stasyshyn.couple_movie.dto.RecommendationResponse;
import vladyslav.stasyshyn.couple_movie.entity.*;
import vladyslav.stasyshyn.couple_movie.exception.*;
import vladyslav.stasyshyn.couple_movie.model.RequestStatus;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.validation.InputBounds;
import vladyslav.stasyshyn.couple_movie.repository.*;
import vladyslav.stasyshyn.couple_movie.limits.PlanLimitsProperties;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WatchGroupService {

    private final WatchGroupRepository groupRepository;
    private final WatchGroupMemberRepository memberRepository;
    private final WatchGroupMovieRepository groupMovieRepository;
    private final WatchGroupMovieRatingRepository ratingRepository;
    private final MovieRepository movieRepository;
    private final UserRepository userRepository;
    private final WatchGroupRequestRepository requestRepository;
    private final Optional<AiRecommendationService> aiRecommendationService;
    private final org.springframework.cache.CacheManager cacheManager;
    private final PlanLimitsProperties limits;

    @Transactional
    public WatchGroupResponse createGroup(User user, String name) {
        if (user.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            throw new SubscriptionLimitExceededException("Group Watch is a Pro feature. Upgrade to create a group.");
        }

        if (!memberRepository.findByUserId(user.getId()).isEmpty()) {
            throw new ConflictException("You are already a member of a watch group. Leave your current group first.");
        }

        WatchGroup group = WatchGroup.builder()
                .name(name)
                .ownerId(user.getId())
                .groupKey(UUID.randomUUID().toString())
                .build();
        group = groupRepository.save(group);

        WatchGroupMember member = WatchGroupMember.builder()
                .groupId(group.getId())
                .userId(user.getId())
                .build();
        memberRepository.save(member);

        return getGroupResponse(group, user);
    }

    @Transactional
    public String joinGroup(User user, String groupKey) {
        if (user.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            throw new SubscriptionLimitExceededException("Group Watch is a Pro feature. Upgrade to join a group.");
        }

        if (!memberRepository.findByUserId(user.getId()).isEmpty()) {
            throw new ConflictException("You are already a member of a watch group. Leave your current group first.");
        }

        WatchGroup group = groupRepository.findByGroupKey(groupKey)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        if (memberRepository.countByGroupId(group.getId()) >= limits.groupMaxMembers()) {
            throw new ConflictException(groupFullMessage());
        }

        Optional<WatchGroupRequest> existingRequest = requestRepository
                .findByGroupIdAndUserIdAndStatus(group.getId(), user.getId(), RequestStatus.PENDING);
        if (existingRequest.isPresent()) {
            throw new ConflictException("You have already sent a pending request to join this group.");
        }

        WatchGroupRequest joinRequest = WatchGroupRequest.builder()
                .groupId(group.getId())
                .userId(user.getId())
                .status(RequestStatus.PENDING)
                .build();
        requestRepository.save(joinRequest);

        return "Join request sent successfully. Waiting for the owner's approval.";
    }

    @Transactional(readOnly = true)
    public List<WatchGroupRequestResponse> getPendingRequests(User user) {
        List<WatchGroup> ownedGroups = groupRepository.findByOwnerId(user.getId());
        if (ownedGroups.isEmpty()) {
            return List.of();
        }
        WatchGroup group = ownedGroups.get(0);
        List<WatchGroupRequest> requests = requestRepository.findByGroupIdAndStatusAndInvitedByOwner(group.getId(), RequestStatus.PENDING, false);

        List<WatchGroupRequestResponse> responseList = new ArrayList<>();
        for (WatchGroupRequest req : requests) {
            User sender = userRepository.findById(req.getUserId()).orElse(null);
            String username = sender != null ? (sender.getDisplayUsername() != null ? sender.getDisplayUsername() : sender.getFirstName()) : "User";
            responseList.add(WatchGroupRequestResponse.builder()
                    .id(req.getId())
                    .userId(req.getUserId())
                    .username(username)
                    .groupName(group.getName())
                    .createdAt(req.getCreatedAt())
                    .build());
        }
        return responseList;
    }

    @Transactional
    public WatchGroupResponse acceptRequest(User user, Long requestId) {
        WatchGroupRequest req = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));

        WatchGroup group = groupRepository.findById(req.getGroupId())
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        if (!group.getOwnerId().equals(user.getId())) {
            throw new ForbiddenException("Only the group owner can accept join requests.");
        }

        // IMP-08 (D-14): only a pending join request from a user who is still on a paid plan.
        if (req.getStatus() != RequestStatus.PENDING || Boolean.TRUE.equals(req.getInvitedByOwner())) {
            throw new ConflictException("This join request is no longer pending.");
        }
        User requester = userRepository.findById(req.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
        if (requester.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            throw new SubscriptionLimitExceededException("This user is no longer on a plan that includes Group Watch.");
        }

        addMemberAtomically(group.getId(), req.getUserId(), "User is already a member of another group.");

        req.setStatus(RequestStatus.ACCEPTED);
        requestRepository.save(req);

        return getGroupResponse(group, user);
    }

    @Transactional
    public void rejectRequest(User user, Long requestId) {
        WatchGroupRequest req = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Request not found"));

        WatchGroup group = groupRepository.findById(req.getGroupId())
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        if (!group.getOwnerId().equals(user.getId())) {
            throw new ForbiddenException("Only the group owner can reject join requests.");
        }

        req.setStatus(RequestStatus.REJECTED);
        requestRepository.save(req);
    }

    @Transactional
    public WatchGroupResponse inviteByUsername(User user, String inviteeUsername) {
        List<WatchGroup> ownedGroups = groupRepository.findByOwnerId(user.getId());
        if (ownedGroups.isEmpty()) {
            throw new ForbiddenException("You do not own a watch group.");
        }
        WatchGroup group = ownedGroups.get(0);

        User invitee = userRepository.findByDisplayUsername(inviteeUsername)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (invitee.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            throw new SubscriptionLimitExceededException("Only users on the PRO plan can be invited to watch groups.");
        }

        if (!memberRepository.findByUserId(invitee.getId()).isEmpty()) {
            throw new ConflictException("User is already a member of another group.");
        }

        if (memberRepository.countByGroupId(group.getId()) >= limits.groupMaxMembers()) {
            throw new ConflictException(groupFullMessage());
        }

        // Check if there is already a pending request/invitation between this user and group
        Optional<WatchGroupRequest> existingOpt = requestRepository.findByGroupIdAndUserIdAndStatus(group.getId(), invitee.getId(), RequestStatus.PENDING);
        if (existingOpt.isPresent()) {
            WatchGroupRequest existing = existingOpt.get();
            if (Boolean.TRUE.equals(existing.getInvitedByOwner())) {
                throw new ConflictException("User has already been invited to this group.");
            } else {
                // User already requested to join, owner is inviting them. We can auto-accept!
                addMemberAtomically(group.getId(), invitee.getId(), "User is already a member of another group.");
                existing.setStatus(RequestStatus.ACCEPTED);
                requestRepository.save(existing);
                return getGroupResponse(group, user);
            }
        }

        WatchGroupRequest invitation = WatchGroupRequest.builder()
                .groupId(group.getId())
                .userId(invitee.getId())
                .status(RequestStatus.PENDING)
                .invitedByOwner(true)
                .build();
        requestRepository.save(invitation);

        return getGroupResponse(group, user);
    }

    @Transactional(readOnly = true)
    public List<WatchGroupRequestResponse> getMyInvitations(User user) {
        List<WatchGroupRequest> requests = requestRepository.findByUserIdAndStatusAndInvitedByOwner(user.getId(), RequestStatus.PENDING, true);
        List<WatchGroupRequestResponse> responseList = new ArrayList<>();
        for (WatchGroupRequest req : requests) {
            WatchGroup group = groupRepository.findById(req.getGroupId()).orElse(null);
            if (group != null) {
                User owner = userRepository.findById(group.getOwnerId()).orElse(null);
                String ownerName = owner != null ? (owner.getDisplayUsername() != null ? owner.getDisplayUsername() : owner.getFirstName()) : "Owner";
                responseList.add(WatchGroupRequestResponse.builder()
                        .id(req.getId())
                        .userId(user.getId())
                        .username(ownerName)
                        .groupName(group.getName())
                        .createdAt(req.getCreatedAt())
                        .build());
            }
        }
        return responseList;
    }

    @Transactional
    public WatchGroupResponse acceptInvitation(User user, Long requestId) {
        WatchGroupRequest req = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found"));

        if (!req.getUserId().equals(user.getId())) {
            throw new ForbiddenException("You can only accept your own invitations.");
        }

        if (req.getStatus() != RequestStatus.PENDING || !Boolean.TRUE.equals(req.getInvitedByOwner())) {
            throw new ConflictException("Invalid invitation state.");
        }

        WatchGroup group = groupRepository.findById(req.getGroupId())
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        addMemberAtomically(group.getId(), user.getId(), "You are already a member of another group.");

        req.setStatus(RequestStatus.ACCEPTED);
        requestRepository.save(req);

        // Cancel other pending requests/invitations for this user
        List<WatchGroupRequest> otherRequests = requestRepository.findByUserIdAndStatusAndInvitedByOwner(user.getId(), RequestStatus.PENDING, true);
        for (WatchGroupRequest other : otherRequests) {
            if (!other.getId().equals(req.getId())) {
                other.setStatus(RequestStatus.REJECTED);
                requestRepository.save(other);
            }
        }

        return getGroupResponse(group, user);
    }

    @Transactional
    public void declineInvitation(User user, Long requestId) {
        WatchGroupRequest req = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found"));

        if (!req.getUserId().equals(user.getId())) {
            throw new ForbiddenException("You can only decline your own invitations.");
        }

        req.setStatus(RequestStatus.REJECTED);
        requestRepository.save(req);
    }

    @Transactional
    public WatchGroupResponse removeMember(User user, String groupKey, Long memberUserId) {
        WatchGroup group = groupRepository.findByGroupKey(groupKey)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        if (!group.getOwnerId().equals(user.getId())) {
            throw new ForbiddenException("Only the owner can remove members from the group.");
        }

        if (memberUserId.equals(user.getId())) {
            throw new BadRequestException("You cannot remove yourself. Leave the group instead.");
        }

        WatchGroupMember member = memberRepository.findByGroupIdAndUserId(group.getId(), memberUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User is not a member of this group."));

        // Delete member
        memberRepository.delete(member);

        // Clean ratings and delete movies added by this user
        List<WatchGroupMovie> movies = groupMovieRepository.findByGroupId(group.getId());
        for (WatchGroupMovie m : movies) {
            ratingRepository.findByGroupMovieIdAndUserId(m.getId(), memberUserId)
                    .ifPresent(ratingRepository::delete);
        }

        List<WatchGroupMovie> moviesAddedByUser = movies.stream()
                .filter(m -> memberUserId.equals(m.getAddedByUserId()))
                .collect(Collectors.toList());
        for (WatchGroupMovie m : moviesAddedByUser) {
            List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(m.getId());
            ratingRepository.deleteAll(ratings);
            groupMovieRepository.delete(m);
        }

        evictGroupRecommendationsCache(group.getId());

        return getGroupResponse(group, user);
    }

    @Transactional
    public void leaveGroup(User user, String groupKey) {
        WatchGroup group = groupRepository.findByGroupKey(groupKey)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        WatchGroupMember member = memberRepository.findByGroupIdAndUserId(group.getId(), user.getId())
                .orElseThrow(() -> new ForbiddenException("You are not a member of this group."));

        if (group.getOwnerId().equals(user.getId())) {
            // Dissolve group entirely
            List<WatchGroupMember> members = memberRepository.findByGroupId(group.getId());
            memberRepository.deleteAll(members);

            List<WatchGroupMovie> movies = groupMovieRepository.findByGroupId(group.getId());
            for (WatchGroupMovie m : movies) {
                List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(m.getId());
                ratingRepository.deleteAll(ratings);
            }
            groupMovieRepository.deleteAll(movies);

            List<WatchGroupRequest> requests = requestRepository.findByGroupId(group.getId());
            requestRepository.deleteAll(requests);

            groupRepository.delete(group);
        } else {
            // Regular member leaves
            memberRepository.delete(member);

            List<WatchGroupMovie> movies = groupMovieRepository.findByGroupId(group.getId());
            for (WatchGroupMovie m : movies) {
                ratingRepository.findByGroupMovieIdAndUserId(m.getId(), user.getId())
                        .ifPresent(ratingRepository::delete);
            }

            List<WatchGroupMovie> moviesAddedByUser = movies.stream()
                    .filter(m -> user.getId().equals(m.getAddedByUserId()))
                    .collect(Collectors.toList());
            for (WatchGroupMovie m : moviesAddedByUser) {
                List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(m.getId());
                ratingRepository.deleteAll(ratings);
                groupMovieRepository.delete(m);
            }
        }
        evictGroupRecommendationsCache(group.getId());
    }

    @Transactional
    public WatchGroupResponse removeMovie(User user, String groupKey, String imdbId) {
        WatchGroup group = getGroupAndCheckMembership(user, groupKey);

        WatchGroupMovie movie = groupMovieRepository.findByGroupIdAndImdbId(group.getId(), imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not found in group watchlist."));

        List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(movie.getId());
        ratingRepository.deleteAll(ratings);

        groupMovieRepository.delete(movie);

        evictGroupRecommendationsCache(group.getId());

        return getGroupResponse(group, user);
    }

    @Transactional
    public WatchGroupResponse addMovie(User user, String groupKey, String imdbId) {
        WatchGroup group = getGroupAndCheckMembership(user, groupKey);

        Optional<WatchGroupMovie> existing = groupMovieRepository.findByGroupIdAndImdbId(group.getId(), imdbId);
        WatchGroupMovie groupMovie;
        if (existing.isEmpty()) {
            Movie movie = movieRepository.findById(imdbId).orElse(null);
            groupMovie = WatchGroupMovie.builder()
                    .groupId(group.getId())
                    .imdbId(imdbId)
                    .title(movie != null ? movie.getTitle() : "")
                    .poster(movie != null ? movie.getPoster() : "")
                    .year(movie != null ? movie.getYear() : "")
                    .genre(movie != null ? movie.getGenre() : "")
                    .addedByUserId(user.getId())
                    .build();
            groupMovie = groupMovieRepository.save(groupMovie);
        } else {
            groupMovie = existing.get();
        }

        // Set current user as wants to watch
        WatchGroupMovieRating rating = ratingRepository.findByGroupMovieIdAndUserId(groupMovie.getId(), user.getId())
                .orElse(WatchGroupMovieRating.builder()
                        .groupMovieId(groupMovie.getId())
                        .userId(user.getId())
                        .build());
        rating.setWantsToWatch(true);
        ratingRepository.save(rating);

        evictGroupRecommendationsCache(group.getId());

        return getGroupResponse(group, user);
    }

    @Transactional
    public void rateOrStatusMovie(User user, String groupKey, String imdbId, Map<String, Object> body) {
        WatchGroup group = getGroupAndCheckMembership(user, groupKey);
        WatchGroupMovie movie = groupMovieRepository.findByGroupIdAndImdbId(group.getId(), imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not in group"));

        if (body.containsKey("watch_status")) {
            movie.setWatchStatus(InputBounds.watchStatus(body.get("watch_status")));
            groupMovieRepository.save(movie);
        }

        if (body.containsKey("rating") || body.containsKey("wants_to_watch")) {
            WatchGroupMovieRating rating = ratingRepository.findByGroupMovieIdAndUserId(movie.getId(), user.getId())
                    .orElse(WatchGroupMovieRating.builder()
                            .groupMovieId(movie.getId())
                            .userId(user.getId())
                            .build());

            if (body.containsKey("rating")) {
                rating.setRating(InputBounds.rating(body.get("rating")));
            }
            if (body.containsKey("wants_to_watch")) {
                rating.setWantsToWatch(InputBounds.bool(body.get("wants_to_watch"), "wants_to_watch"));
            }
            ratingRepository.save(rating);
        }
    }

    @Transactional(readOnly = true)
    public WatchGroupResponse getGroupData(User user, String groupKey) {
        WatchGroup group = getGroupAndCheckMembership(user, groupKey);
        return getGroupResponse(group, user);
    }

    @Transactional(readOnly = true)
    public List<WatchGroupResponse> getUserGroups(User user) {
        List<WatchGroupMember> memberships = memberRepository.findByUserId(user.getId());
        List<Long> groupIds = memberships.stream().map(WatchGroupMember::getGroupId).collect(Collectors.toList());
        if (groupIds.isEmpty()) {
            return List.of();
        }
        List<WatchGroup> groups = groupRepository.findAllById(groupIds);
        return groups.stream().map(g -> getGroupResponse(g, user)).collect(Collectors.toList());
    }

    /**
     * IMP-08 (D-14): adds a member while holding the group's row lock, so the size check and the insert
     * happen one at a time per group and parallel accepts cannot pass the maximum. The unique index on
     * watch_group_members.user_id (V4) keeps a user in at most one group.
     */
    private void addMemberAtomically(Long groupId, Long userId, String alreadyMemberMessage) {
        groupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        if (memberRepository.countByGroupId(groupId) >= limits.groupMaxMembers()) {
            throw new ConflictException(groupFullMessage());
        }
        if (!memberRepository.findByUserId(userId).isEmpty()) {
            throw new ConflictException(alreadyMemberMessage);
        }
        memberRepository.saveAndFlush(WatchGroupMember.builder().groupId(groupId).userId(userId).build());
    }

    private String groupFullMessage() {
        return "Group is full (max " + limits.groupMaxMembers() + " members).";
    }

    private WatchGroup getGroupAndCheckMembership(User user, String groupKey) {
        WatchGroup group = groupRepository.findByGroupKey(groupKey)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        if (memberRepository.findByGroupIdAndUserId(group.getId(), user.getId()).isEmpty()) {
            throw new ForbiddenException("You are not a member of this group.");
        }
        return group;
    }

    private WatchGroupResponse getGroupResponse(WatchGroup group, User currentUser) {
        List<WatchGroupMember> members = memberRepository.findByGroupId(group.getId());
        List<Long> memberIds = members.stream().map(WatchGroupMember::getUserId).collect(Collectors.toList());
        List<User> users = userRepository.findAllById(memberIds);

        List<WatchGroupResponse.MemberDto> memberDtos = users.stream().map(u -> WatchGroupResponse.MemberDto.builder()
                .userId(u.getId())
                .username(u.getDisplayUsername() != null ? u.getDisplayUsername() : u.getFirstName())
                .build()).collect(Collectors.toList());

        List<WatchGroupMovie> movies = groupMovieRepository.findByGroupId(group.getId());
        List<WatchGroupResponse.GroupMovieDto> movieDtos = new ArrayList<>();

        // IMP-05 (D-19): three batch queries instead of two (or more) per movie.
        Map<Long, List<WatchGroupMovieRating>> ratingsByMovie = movies.isEmpty() ? Map.of()
                : ratingRepository.findByGroupMovieIdIn(movies.stream().map(WatchGroupMovie::getId).toList())
                        .stream().collect(Collectors.groupingBy(WatchGroupMovieRating::getGroupMovieId));
        Map<String, Movie> moviesById = movies.isEmpty() ? Map.of()
                : movieRepository.findAllById(movies.stream().map(WatchGroupMovie::getImdbId).distinct().toList())
                        .stream().collect(Collectors.toMap(Movie::getImdbId, mv -> mv, (a, b) -> a));
        Map<Long, User> usersById = new HashMap<>();
        users.forEach(u -> usersById.put(u.getId(), u));
        List<Long> formerMemberIds = ratingsByMovie.values().stream().flatMap(List::stream)
                .map(WatchGroupMovieRating::getUserId).filter(id -> !usersById.containsKey(id)).distinct().toList();
        if (!formerMemberIds.isEmpty()) {
            userRepository.findAllById(formerMemberIds).forEach(u -> usersById.put(u.getId(), u));
        }

        for (WatchGroupMovie m : movies) {
            List<WatchGroupMovieRating> ratings = ratingsByMovie.getOrDefault(m.getId(), List.of());
            List<Long> matchedUserIds = ratings.stream()
                    .filter(WatchGroupMovieRating::isWantsToWatch)
                    .map(WatchGroupMovieRating::getUserId)
                    .collect(Collectors.toList());

            Double myRating = ratings.stream()
                    .filter(r -> r.getUserId().equals(currentUser.getId()))
                    .findFirst()
                    .map(WatchGroupMovieRating::getRating)
                    .orElse(null);

            List<WatchGroupResponse.MemberRatingDto> ratingDtos = new ArrayList<>();
            for (WatchGroupMovieRating r : ratings) {
                if (r.getRating() != null && r.getRating() > 0) {
                    User rUser = usersById.get(r.getUserId());
                    String rUsername = rUser != null ? (rUser.getDisplayUsername() != null ? rUser.getDisplayUsername() : rUser.getFirstName()) : "User";
                    ratingDtos.add(WatchGroupResponse.MemberRatingDto.builder()
                            .username(rUsername)
                            .rating(r.getRating())
                            .build());
                }
            }

            Movie movieObj = moviesById.get(m.getImdbId());
            Double imdbRating = movieObj != null ? movieObj.getImdbRating() : null;
            String awards = movieObj != null ? movieObj.getAwards() : null;

            movieDtos.add(WatchGroupResponse.GroupMovieDto.builder()
                    .id(m.getId())
                    .imdbId(m.getImdbId())
                    .title(m.getTitle())
                    .poster(m.getPoster())
                    .year(m.getYear())
                    .genre(m.getGenre())
                    .addedByUserId(m.getAddedByUserId())
                    .watchStatus(m.getWatchStatus())
                    .matchedUserIds(matchedUserIds)
                    .myRating(myRating)
                    .ratings(ratingDtos)
                    .imdbRating(imdbRating)
                    .awards(awards)
                    .build());
        }

        return WatchGroupResponse.builder()
                .id(group.getId())
                .name(group.getName())
                .groupKey(group.getGroupKey())
                .ownerId(group.getOwnerId())
                .members(memberDtos)
                .movies(movieDtos)
                .build();
    }

    @Transactional
    public void handleUserDowngrade(Long userId) {
        List<WatchGroupMember> memberships = memberRepository.findByUserId(userId);
        if (memberships.isEmpty()) {
            return;
        }

        WatchGroupMember member = memberships.get(0);
        Optional<WatchGroup> groupOpt = groupRepository.findById(member.getGroupId());
        if (groupOpt.isPresent()) {
            WatchGroup group = groupOpt.get();
            if (group.getOwnerId().equals(userId)) {
                // Dissolve group entirely
                List<WatchGroupMember> members = memberRepository.findByGroupId(group.getId());
                memberRepository.deleteAll(members);

                List<WatchGroupMovie> movies = groupMovieRepository.findByGroupId(group.getId());
                for (WatchGroupMovie m : movies) {
                    List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(m.getId());
                    ratingRepository.deleteAll(ratings);
                }
                groupMovieRepository.deleteAll(movies);

                List<WatchGroupRequest> requests = requestRepository.findByGroupId(group.getId());
                requestRepository.deleteAll(requests);

                groupRepository.delete(group);
            } else {
                // Regular member leaves/removed
                memberRepository.delete(member);

                List<WatchGroupMovie> movies = groupMovieRepository.findByGroupId(group.getId());
                for (WatchGroupMovie m : movies) {
                    ratingRepository.findByGroupMovieIdAndUserId(m.getId(), userId)
                            .ifPresent(ratingRepository::delete);
                }

                List<WatchGroupMovie> moviesAddedByUser = movies.stream()
                        .filter(m -> userId.equals(m.getAddedByUserId()))
                        .collect(Collectors.toList());
                for (WatchGroupMovie m : moviesAddedByUser) {
                    List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(m.getId());
                    ratingRepository.deleteAll(ratings);
                    groupMovieRepository.delete(m);
                }
            }
            evictGroupRecommendationsCache(group.getId());
        }
    }

    public RecommendationResponse getGroupRecommendations(User user, String groupKey) {
        WatchGroup group = getGroupAndCheckMembership(user, groupKey);
        return aiRecommendationService.map(service -> {
            try {
                return service.getGroupRecommendations(group.getId());
            } catch (Exception e) {
                log.error("Group recommendations failed for group {}", group.getId(), e);
                return new RecommendationResponse(List.of(), "Failed to generate recommendations. Please try again later.");
            }
        }).orElseThrow(() -> new ServiceUnavailableException("AI recommendation service is not available"));
    }

    private void evictGroupRecommendationsCache(Long groupId) {
        if (cacheManager != null) {
            var cache = cacheManager.getCache("groupRecommendations");
            if (cache != null) {
                cache.evict(groupId);
            }
        }
    }
}
