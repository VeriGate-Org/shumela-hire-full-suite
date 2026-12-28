package com.arthmatic.shumelahire.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The caller's address, as seen through CloudFront.
 *
 * <p>{@code getRemoteAddr()} behind a CDN is the edge, not the visitor — which would collapse every
 * caller into one. The first entry in {@code X-Forwarded-For} is the client.
 *
 * <p>Register #136. This existed twice, character for character, in {@code RateLimitFilter} and
 * {@code PublicJobPostingController}, and the audit trail needed a third. One copy, so the proxy
 * topology is a thing that changes in one place.
 *
 * <p><b>What this value is, and is not.</b> The first {@code X-Forwarded-For} entry is
 * client-<em>claimed</em>: CloudFront appends to the header rather than replacing it, so anyone who
 * can reach the origin directly can put whatever they like in front. Behind CloudFront, with the
 * origin not publicly reachable, it is trustworthy in practice — but it is corroboration, not proof
 * of who sat at a keyboard, and anything reading it for an audit or security purpose should treat it
 * that way.
 */
public final class ClientIp {

    private ClientIp() {
    }

    /** The caller's address, or null when there is no usable one. */
    public static String of(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? null : remote;
    }
}
