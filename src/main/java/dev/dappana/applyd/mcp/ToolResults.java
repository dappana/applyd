package dev.dappana.applyd.mcp;

import java.util.List;

import dev.dappana.applyd.sheets.ApplicationRow;

/**
 * JSON result shapes returned by the MCP tools.
 */
public final class ToolResults {

	private ToolResults() {
	}

	public record ApplicationSummary(String applicationId, String company, String position, String dateApplied,
			String status, String folderLink) {

		static ApplicationSummary of(ApplicationRow row) {
			return new ApplicationSummary(row.applicationId(), row.company(), row.position(), row.dateApplied(),
					row.status(), row.folderLink());
		}

	}

	public record LoggedApplication(String message, String applicationId, String company, String position,
			String dateApplied, String status, String folderLink, String resumeDocLink, String coverLetterDocLink) {
	}

	public record SearchResult(int totalMatches, int returned, List<ApplicationSummary> applications) {
	}

	public record ResumeResult(ApplicationSummary application, String resumeDocName, String resumeDocLink,
			String resumeText) {
	}

	public record StatusUpdate(String message, String applicationId, String company, String position,
			String previousStatus, String newStatus) {
	}

}
