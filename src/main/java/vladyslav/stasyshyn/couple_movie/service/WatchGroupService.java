package vladyslav.stasyshyn.couple_movie.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vladyslav.stasyshyn.couple_movie.dto.WatchGroupResponse;
import vladyslav.stasyshyn.couple_movie.entity.*;
import vladyslav.stasyshyn.couple_movie.exception.ResourceNotFoundException;
import vladyslav.stasyshyn.couple_movie.exception.SubscriptionLimitExceededException;
import vladyslav.stasyshyn.couple_movie.model.SubscriptionPlan;
import vladyslav.stasyshyn.couple_movie.model.WatchStatus;
import vladyslav.stasyshyn.couple_movie.repository.*;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class WatchGroupService {

    private final WatchGroupRepository groupRepository;
    private final WatchGroupMemberRepository memberRepository;
    private final WatchGroupMovieRepository groupMovieRepository;
    private final WatchGroupMovieRatingRepository ratingRepository;
    private final MovieRepository movieRepository;
    private final UserRepository userRepository;

    @Transactional
    public WatchGroupResponse createGroup(User user, String name) {
        if (user.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            throw new SubscriptionLimitExceededException("Group Watch is a Pro feature. Upgrade to create a group.");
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
    public WatchGroupResponse joinGroup(User user, String groupKey) {
        if (user.getSubscriptionPlan() == SubscriptionPlan.FREE) {
            throw new SubscriptionLimitExceededException("Group Watch is a Pro feature. Upgrade to join a group.");
        }

        WatchGroup group = groupRepository.findByGroupKey(groupKey)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));

        if (memberRepository.findByGroupIdAndUserId(group.getId(), user.getId()).isEmpty()) {
            if (memberRepository.countByGroupId(group.getId()) >= 7) {
                throw new IllegalStateException("Group is full (max 7 members).");
            }

            WatchGroupMember member = WatchGroupMember.builder()
                    .groupId(group.getId())
                    .userId(user.getId())
                    .build();
            memberRepository.save(member);
        }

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

        return getGroupResponse(group, user);
    }

    @Transactional
    public void rateOrStatusMovie(User user, String groupKey, String imdbId, Map<String, Object> body) {
        WatchGroup group = getGroupAndCheckMembership(user, groupKey);
        WatchGroupMovie movie = groupMovieRepository.findByGroupIdAndImdbId(group.getId(), imdbId)
                .orElseThrow(() -> new ResourceNotFoundException("Movie not in group"));

        if (body.containsKey("watch_status")) {
            movie.setWatchStatus(WatchStatus.valueOf(String.valueOf(body.get("watch_status"))));
            groupMovieRepository.save(movie);
        }

        if (body.containsKey("rating") || body.containsKey("wants_to_watch")) {
            WatchGroupMovieRating rating = ratingRepository.findByGroupMovieIdAndUserId(movie.getId(), user.getId())
                    .orElse(WatchGroupMovieRating.builder()
                            .groupMovieId(movie.getId())
                            .userId(user.getId())
                            .build());

            if (body.containsKey("rating")) {
                rating.setRating(Double.parseDouble(String.valueOf(body.get("rating"))));
            }
            if (body.containsKey("wants_to_watch")) {
                rating.setWantsToWatch(Boolean.parseBoolean(String.valueOf(body.get("wants_to_watch"))));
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

    private WatchGroup getGroupAndCheckMembership(User user, String groupKey) {
        WatchGroup group = groupRepository.findByGroupKey(groupKey)
                .orElseThrow(() -> new ResourceNotFoundException("Group not found"));
        if (memberRepository.findByGroupIdAndUserId(group.getId(), user.getId()).isEmpty()) {
            throw new IllegalStateException("You are not a member of this group.");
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

        for (WatchGroupMovie m : movies) {
            List<WatchGroupMovieRating> ratings = ratingRepository.findByGroupMovieId(m.getId());
            List<Long> matchedUserIds = ratings.stream()
                    .filter(WatchGroupMovieRating::isWantsToWatch)
                    .map(WatchGroupMovieRating::getUserId)
                    .collect(Collectors.toList());

            Double myRating = ratings.stream()
                    .filter(r -> r.getUserId().equals(currentUser.getId()))
                    .map(WatchGroupMovieRating::getRating)
                    .findFirst()
                    .orElse(null);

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
                    .build());
        }

        return WatchGroupResponse.builder()
                .id(group.getId())
                .name(group.getName())
                .groupKey(group.getGroupKey())
                .members(memberDtos)
                .movies(movieDtos)
                .build();
    }
}
