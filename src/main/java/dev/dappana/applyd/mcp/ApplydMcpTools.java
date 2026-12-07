package dev.dappana.applyd.mcp;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import dev.dappana.applyd.auth.CurrentUser;
import dev.dappana.applyd.auth.GoogleApiExecutor;
import dev.dappana.applyd.auth.GoogleAuthorizationException;
import dev.dappana.applyd.drive.DriveFile;
import dev.dappana.applyd.drive.GoogleDriveService;
import dev.dappana.applyd.mcp.ToolResults.ApplicationSummary;
import dev.dappana.applyd.mcp.ToolResults.LoggedApplication;
import dev.dappana.applyd.mcp.ToolResults.ResumeResult;
import dev.dappana.applyd.mcp.ToolResults.SearchResult;
import dev.dappana.applyd.mcp.ToolResults.StatusUpdate;
import dev.dappana.applyd.sheets.ApplicationRow;
import dev.dappana.applyd.sheets.ApplicationStatus;
import dev.dappana.applyd.sheets.GoogleSheetsService;
import dev.dappana.applyd.user.User;
import dev.dappana.applyd.user.UserRepository;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/**
 * The MCP tools exposed at /mcp. All data is read from and written to the signed-in user's own Google Drive.
 * Exceptions carry user-facing messages; Spring AI returns them to the model as tool errors.
 */
@Service
public class ApplydMcpTools {

	private static final int DEFAULT_RESULT_LIMIT = 20;

	private static final String RESUME_PREFIX = "Resume_";

	private final CurrentUser currentUser;

	private final UserRepository users;

	private final GoogleApiExecutor google;

	private final GoogleDriveService drive;

	private final GoogleSheetsService sheets;

	public ApplydMcpTools(CurrentUser currentUser, UserRepository users, GoogleApiExecutor google,
			GoogleDriveService drive, GoogleSheetsService sheets) {
		this.currentUser = currentUser;
		this.users = users;
		this.google = google;
		this.drive = drive;
		this.sheets = sheets;
	}

	@Tool(name = "log_application",
			description = "Logs a new job application to the user's Google Sheet tracker and saves the tailored resume "
					+ "(and optional cover letter) as a native Google Doc inside a dedicated Google Drive folder. "
					+ "Pass the complete, final resume text exactly as it was used for this application.")
	public LoggedApplication logApplication(
			@ToolParam(description = "Name of the company.") String company,
			@ToolParam(description = "Job title/role applied for.") String position,
			@ToolParam(description = "Full text/Markdown of the resume version used.") String resumeMarkdown,
			@ToolParam(required = false, description = "Full text/Markdown of the cover letter, if one was drafted.") String coverLetterMarkdown,
			@ToolParam(required = false, description = "ISO date (YYYY-MM-DD) the application was submitted. Defaults to today.") String dateApplied,
			@ToolParam(required = false, description = "Application status: SAVED, APPLIED, INTERVIEWING, OFFER or REJECTED. Defaults to APPLIED.") String status) {
		requireText(company, "company");
		requireText(position, "position");
		requireText(resumeMarkdown, "resumeMarkdown");
		String date = parseDate(dateApplied);
		ApplicationStatus applicationStatus = ApplicationMatcher.hasText(status) ? ApplicationStatus.parse(status)
				: ApplicationStatus.APPLIED;
		String companyName = company.trim();
		String positionName = position.trim();

		UUID userId = currentUser.id();
		User user = loadUser(userId);
		String applicationId = UUID.randomUUID().toString().substring(0, 8);

		String folderName = sanitizeFileName(companyName + " - " + positionName + " (" + date + ")");
		DriveFile folder = google.call(userId, token -> drive.createFolder(token, folderName, user.getRootFolderId()));

		String docSuffix = sanitizeFileName(companyName) + "_" + date;
		DriveFile resume = google.call(userId,
				token -> drive.uploadMarkdownAsGoogleDoc(token, RESUME_PREFIX + docSuffix, resumeMarkdown, folder.id()));
		DriveFile coverLetter = null;
		if (ApplicationMatcher.hasText(coverLetterMarkdown)) {
			coverLetter = google.call(userId, token -> drive.uploadMarkdownAsGoogleDoc(token,
					"CoverLetter_" + docSuffix, coverLetterMarkdown, folder.id()));
		}

		ApplicationRow row = new ApplicationRow(0, applicationId, companyName, positionName, date,
				applicationStatus.name(), folder.id(), folder.webViewLink());
		google.run(userId, token -> sheets.appendRow(token, user.getTrackerSheetId(), row));

		String message = "Logged application " + applicationId + " for " + positionName + " at " + companyName
				+ " (" + applicationStatus.name() + "). Resume" + (coverLetter != null ? " and cover letter" : "")
				+ " saved to Google Drive: " + folder.webViewLink();
		return new LoggedApplication(message, applicationId, companyName, positionName, date, applicationStatus.name(),
				folder.webViewLink(), resume.webViewLink(), coverLetter != null ? coverLetter.webViewLink() : null);
	}

	@Tool(name = "search_applications",
			description = "Searches and lists tracked job applications from the user's Google Sheet by company name or "
					+ "application status. With no filters, returns the 20 most recently logged applications.")
	public SearchResult searchApplications(
			@ToolParam(required = false, description = "Partial or full company name filter (case-insensitive).") String company,
			@ToolParam(required = false, description = "Filter by status: SAVED, APPLIED, INTERVIEWING, OFFER or REJECTED.") String status) {
		ApplicationStatus statusFilter = ApplicationMatcher.hasText(status) ? ApplicationStatus.parse(status) : null;
		List<ApplicationRow> rows = readRows();

		// Most recently logged (lowest in the sheet) first.
		List<ApplicationRow> matches = rows.stream()
			.filter(row -> ApplicationMatcher.companyMatches(row, company))
			.filter(row -> statusFilter == null || statusFilter.name().equalsIgnoreCase(row.status()))
			.sorted(Comparator.comparingInt(ApplicationRow::rowNumber).reversed())
			.toList();
		boolean filtered = ApplicationMatcher.hasText(company) || statusFilter != null;
		List<ApplicationSummary> results = new ArrayList<>();
		for (ApplicationRow row : filtered ? matches : matches.subList(0, Math.min(DEFAULT_RESULT_LIMIT, matches.size()))) {
			results.add(ApplicationSummary.of(row));
		}
		return new SearchResult(matches.size(), results.size(), results);
	}

	@Tool(name = "get_application_resume",
			description = "Retrieves the exact text of the resume stored in Google Drive for a specific past job "
					+ "application so the AI can review, summarize, or compare it. Provide applicationId when known; "
					+ "otherwise company.")
	public ResumeResult getApplicationResume(
			@ToolParam(required = false, description = "Company name to look up.") String company,
			@ToolParam(required = false, description = "Specific Application ID from the tracker sheet.") String applicationId) {
		UUID userId = currentUser.id();
		User user = loadUser(userId);
		List<ApplicationRow> rows = google.call(userId, token -> sheets.readRows(token, user.getTrackerSheetId()));
		ApplicationRow row = ApplicationMatcher.findOne(rows, applicationId, company);
		if (!ApplicationMatcher.hasText(row.folderId())) {
			throw new IllegalArgumentException("Application " + row.applicationId() + " has no Drive folder recorded.");
		}

		List<DriveFile> files = google.call(userId, token -> drive.listChildren(token, row.folderId()));
		DriveFile resume = files.stream()
			.filter(file -> GoogleDriveService.DOCUMENT_MIME_TYPE.equals(file.mimeType()))
			.filter(file -> file.name() != null && file.name().contains(RESUME_PREFIX))
			.findFirst()
			.orElseThrow(() -> new IllegalArgumentException(
					"No resume Google Doc (name containing 'Resume_') was found in the folder for application "
							+ row.applicationId() + "."));
		String text = google.call(userId, token -> drive.exportAsPlainText(token, resume.id()));
		return new ResumeResult(ApplicationSummary.of(row), resume.name(), resume.webViewLink(), text);
	}

	@Tool(name = "update_application_status",
			description = "Updates the status (e.g. INTERVIEWING, OFFER, REJECTED) of an existing job application in the "
					+ "user's Google Sheet. Provide applicationId when known; otherwise company.")
	public StatusUpdate updateApplicationStatus(
			@ToolParam(required = false, description = "Exact Application ID.") String applicationId,
			@ToolParam(required = false, description = "Company name (used if applicationId is omitted).") String company,
			@ToolParam(description = "Updated status: SAVED, APPLIED, INTERVIEWING, OFFER or REJECTED.") String newStatus) {
		ApplicationStatus status = ApplicationStatus.parse(newStatus);
		UUID userId = currentUser.id();
		User user = loadUser(userId);
		List<ApplicationRow> rows = google.call(userId, token -> sheets.readRows(token, user.getTrackerSheetId()));
		ApplicationRow row = ApplicationMatcher.findOne(rows, applicationId, company);

		google.run(userId, token -> sheets.updateStatus(token, user.getTrackerSheetId(), row.rowNumber(), status));
		String message = "Updated " + row.company() + " - " + row.position() + " (" + row.applicationId() + ") from "
				+ (row.status().isEmpty() ? "(blank)" : row.status()) + " to " + status.name() + ".";
		return new StatusUpdate(message, row.applicationId(), row.company(), row.position(), row.status(),
				status.name());
	}

	private List<ApplicationRow> readRows() {
		UUID userId = currentUser.id();
		User user = loadUser(userId);
		return google.call(userId, token -> sheets.readRows(token, user.getTrackerSheetId()));
	}

	private User loadUser(UUID userId) {
		return users.findById(userId)
			.orElseThrow(() -> new GoogleAuthorizationException(
					"No Applyd account was found for this connection. Please reconnect the connector."));
	}

	private static String parseDate(String dateApplied) {
		if (!ApplicationMatcher.hasText(dateApplied)) {
			return LocalDate.now().toString();
		}
		try {
			return LocalDate.parse(dateApplied.trim()).toString();
		}
		catch (DateTimeParseException ex) {
			throw new IllegalArgumentException("dateApplied must be an ISO date (YYYY-MM-DD), got '" + dateApplied + "'.");
		}
	}

	private static void requireText(String value, String name) {
		if (!ApplicationMatcher.hasText(value)) {
			throw new IllegalArgumentException(name + " is required.");
		}
	}

	/** Drive allows almost any name, but keep names tidy and free of path-like separators. */
	static String sanitizeFileName(String name) {
		return name.replaceAll("[\\\\/\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
	}

}
