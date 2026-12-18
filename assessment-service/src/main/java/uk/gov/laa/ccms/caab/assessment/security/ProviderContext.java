package uk.gov.laa.ccms.caab.assessment.security;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import uk.gov.laa.ccms.caab.assessment.exception.ApplicationException;

/** Holds the validated caller provider identifier for the current request thread. */
public final class ProviderContext {

  public static final String HEADER_NAME = "Caab-Provider-Id";

  /** Width of the {@code OWNER_ID} column, which bounds any legacy zero-padded owner value. */
  private static final int OWNER_ID_COLUMN_LENGTH = 255;

  private static final Pattern POSITIVE_DECIMAL_PROVIDER_ID = Pattern.compile("[0-9]+");

  private static final ThreadLocal<String> CURRENT_PROVIDER_ID = new ThreadLocal<>();

  private ProviderContext() {}

  /**
   * Checks whether a candidate provider identifier is a positive decimal identifier after trimming.
   *
   * @param value the candidate header or provider identifier value
   * @return {@code true} if the value can be normalized to a positive decimal identifier
   */
  public static boolean isValidProviderId(final String value) {
    return normalizeProviderId(value).isPresent();
  }

  /** Canonicalizes a positive decimal provider identifier. */
  public static Optional<String> canonicalPositiveProviderId(final String value) {
    if (value == null) {
      return Optional.empty();
    }

    String trimmed = value.trim();
    if (!POSITIVE_DECIMAL_PROVIDER_ID.matcher(trimmed).matches()) {
      return Optional.empty();
    }
    BigInteger providerId = new BigInteger(trimmed);
    if (providerId.signum() <= 0) {
      return Optional.empty();
    }
    return Optional.of(providerId.toString());
  }

  /** Normalizes a provider identifier to its canonical positive decimal form. */
  public static Optional<String> normalizeProviderId(final String value) {
    return canonicalPositiveProviderId(value);
  }

  /**
   * Returns the canonical provider identifier and legacy zero-padded representations that may exist
   * in persisted data, up to the width of the owner column.
   */
  public static List<String> providerIdVariants(final String value) {
    Optional<String> normalized = normalizeProviderId(value);
    if (normalized.isEmpty()) {
      return List.of();
    }

    String canonical = normalized.orElseThrow();
    List<String> variants = new ArrayList<>();
    variants.add(canonical);
    for (int padding = 1; padding <= OWNER_ID_COLUMN_LENGTH - canonical.length(); padding++) {
      variants.add("0".repeat(padding) + canonical);
    }
    return List.copyOf(variants);
  }

  /**
   * Stores the canonical positive decimal provider identifier for the current request thread.
   *
   * @param providerId the provider identifier to store
   * @throws ApplicationException if the value is null, blank, or non-numeric
   */
  public static void setProviderId(final String providerId) {
    Optional<String> normalized = normalizeProviderId(providerId);
    if (normalized.isEmpty()) {
      throw new ApplicationException(
          "Missing or invalid required header: " + HEADER_NAME, HttpStatus.BAD_REQUEST);
    }
    CURRENT_PROVIDER_ID.set(normalized.orElseThrow());
  }

  /**
   * Returns the current request's provider identifier, or {@code null} if none is set.
   *
   * @return the current provider identifier or {@code null}
   */
  public static String getProviderId() {
    return CURRENT_PROVIDER_ID.get();
  }

  /**
   * Returns the current request's validated provider identifier, throwing a 400 Bad Request {@link
   * ApplicationException} if absent or invalid.
   *
   * @return the validated provider identifier
   * @throws ApplicationException if no valid provider identifier is present
   */
  public static String getRequiredProviderId() {
    String providerId = CURRENT_PROVIDER_ID.get();
    Optional<String> normalized = normalizeProviderId(providerId);
    if (normalized.isEmpty()) {
      throw new ApplicationException(
          "Missing required header: " + HEADER_NAME, HttpStatus.BAD_REQUEST);
    }
    return normalized.orElseThrow();
  }

  /** Clears the provider identifier bound to the current thread. */
  public static void clear() {
    CURRENT_PROVIDER_ID.remove();
  }
}
