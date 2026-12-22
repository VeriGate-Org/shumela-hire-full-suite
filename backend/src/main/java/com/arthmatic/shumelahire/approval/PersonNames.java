package com.arthmatic.shumelahire.approval;

import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Turns a stored actor reference into a person's name, looking each one up once.
 *
 * <p>Most sources store a user id; salary recommendations store the sign-in name, so that is tried
 * second. An id that matches nobody becomes null rather than being printed. Create one per request.
 */
final class PersonNames {

    private static final Logger logger = LoggerFactory.getLogger(PersonNames.class);

    private final UserDataRepository users;
    private final Map<String, Optional<String>> seen = new HashMap<>();

    PersonNames(UserDataRepository users) {
        this.users = users;
    }

    String of(String reference) {
        if (reference == null || reference.isBlank()) return null;
        return seen.computeIfAbsent(reference, r -> Optional.ofNullable(lookUp(r))).orElse(null);
    }

    private String lookUp(String reference) {
        boolean looksLikeId = reference.matches(
                "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        String fallback = looksLikeId ? null : reference;
        if (users == null) return fallback;
        try {
            return users.findById(reference)
                    .or(() -> users.findByUsername(reference))
                    .map(PersonNames::nameOf)
                    .orElse(fallback);
        } catch (RuntimeException e) {
            logger.warn("Approvals: could not name user {}", reference, e);
            return fallback;
        }
    }

    private static String nameOf(User user) {
        String full = ((user.getFirstName() == null ? "" : user.getFirstName()) + " "
                + (user.getLastName() == null ? "" : user.getLastName())).trim();
        return full.isEmpty() ? user.getEmail() : full;
    }
}
