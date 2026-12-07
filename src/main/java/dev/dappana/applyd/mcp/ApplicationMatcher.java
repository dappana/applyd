package dev.dappana.applyd.mcp;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import dev.dappana.applyd.sheets.ApplicationRow;

/**
 * Finds a single tracked application by ID or company name, refusing to guess when a company is ambiguous.
 */
final class ApplicationMatcher {

	private ApplicationMatcher() {
	}

	static ApplicationRow findOne(List<ApplicationRow> rows, String applicationId, String company) {
		if (hasText(applicationId)) {
			String id = applicationId.trim();
			return rows.stream()
				.filter(row -> row.applicationId().equalsIgnoreCase(id))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException("No application found with ID '" + id + "'."));
		}
		if (!hasText(company)) {
			throw new IllegalArgumentException("Provide either applicationId or company.");
		}
		String needle = normalize(company);
		List<ApplicationRow> exact = rows.stream().filter(row -> normalize(row.company()).equals(needle)).toList();
		List<ApplicationRow> matches = exact.isEmpty()
				? rows.stream().filter(row -> normalize(row.company()).contains(needle)).toList() : exact;
		if (matches.isEmpty()) {
			throw new IllegalArgumentException("No application found for company '" + company.trim() + "'.");
		}
		if (matches.size() > 1) {
			String options = matches.stream()
				.map(row -> row.applicationId() + " (" + row.company() + " - " + row.position() + ", "
						+ row.dateApplied() + ", " + row.status() + ")")
				.collect(Collectors.joining("; "));
			throw new IllegalArgumentException("Multiple applications match '" + company.trim()
					+ "'. Ask the user which one and retry with its applicationId: " + options);
		}
		return matches.get(0);
	}

	static boolean companyMatches(ApplicationRow row, String company) {
		return !hasText(company) || normalize(row.company()).contains(normalize(company));
	}

	static String normalize(String value) {
		return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
	}

	static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}

}
