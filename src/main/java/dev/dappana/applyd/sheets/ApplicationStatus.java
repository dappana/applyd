package dev.dappana.applyd.sheets;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Allowed values for the Status column.
 */
public enum ApplicationStatus {

	SAVED, APPLIED, INTERVIEWING, OFFER, REJECTED;

	public static final String ALLOWED_VALUES = Arrays.stream(values())
		.map(Enum::name)
		.collect(Collectors.joining(", "));

	/**
	 * Parses a status leniently ("interviewing", " Offer ") and rejects unknown values with a helpful message.
	 */
	public static ApplicationStatus parse(String value) {
		String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
		for (ApplicationStatus status : values()) {
			if (status.name().equals(normalized)) {
				return status;
			}
		}
		throw new IllegalArgumentException("Invalid status '" + value + "'. Use one of: " + ALLOWED_VALUES + ".");
	}

}
