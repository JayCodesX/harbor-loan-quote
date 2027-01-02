package com.jaycodesx.mortgage.apikey;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What the account page sends to create a key. There is deliberately no owner and no scope list
 * here: both are decided from the signed-in user's token, and anything else a request carries
 * is ignored.
 *
 * @param name          a label so the owner can tell their keys apart
 * @param staffAccess   true to also ask for the staff scope; only an admin account may
 * @param expiresInDays optional lifetime, 1 to 365 days; no value means the key does not expire
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ApiKeyCreateRequestDto(
        String name,
        Boolean staffAccess,
        Integer expiresInDays
) {
}
