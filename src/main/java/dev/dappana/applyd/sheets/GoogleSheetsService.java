package dev.dappana.applyd.sheets;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Thin client for the Google Sheets REST API v4, operating on the first sheet of the tracker spreadsheet.
 * Every method takes the caller's Google access token.
 */
@Service
public class GoogleSheetsService {

	private static final String HEADER_RANGE = "A1:G1";

	private static final String DATA_RANGE = "A2:G";

	private static final String APPEND_RANGE = "A1:G";

	private final RestClient restClient = RestClient.builder()
		.baseUrl("https://sheets.googleapis.com/v4/spreadsheets")
		.build();

	public void writeHeader(String accessToken, String spreadsheetId) {
		restClient.put()
			.uri(b -> b.path("/{id}/values/{range}").queryParam("valueInputOption", "RAW").build(spreadsheetId, HEADER_RANGE))
			.headers(h -> h.setBearerAuth(accessToken))
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("values", List.of(ApplicationRow.HEADER)))
			.retrieve()
			.toBodilessEntity();
	}

	/**
	 * Appends a row. RAW input is used so user-supplied text (company, position) is never interpreted as a formula.
	 */
	public void appendRow(String accessToken, String spreadsheetId, ApplicationRow row) {
		restClient.post()
			.uri(b -> b.path("/{id}/values/{range}:append")
				.queryParam("valueInputOption", "RAW")
				.queryParam("insertDataOption", "INSERT_ROWS")
				.build(spreadsheetId, APPEND_RANGE))
			.headers(h -> h.setBearerAuth(accessToken))
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("values", List.of(row.toCells())))
			.retrieve()
			.toBodilessEntity();
	}

	/** Reads all data rows (A2:G) in sheet order, skipping completely blank rows. */
	public List<ApplicationRow> readRows(String accessToken, String spreadsheetId) {
		ValueRange range = restClient.get()
			.uri(b -> b.path("/{id}/values/{range}").build(spreadsheetId, DATA_RANGE))
			.headers(h -> h.setBearerAuth(accessToken))
			.retrieve()
			.body(ValueRange.class);
		List<ApplicationRow> rows = new ArrayList<>();
		if (range == null || range.values() == null) {
			return rows;
		}
		for (int i = 0; i < range.values().size(); i++) {
			List<Object> cells = range.values().get(i);
			ApplicationRow row = ApplicationRow.fromCells(i + 2, cells == null ? List.of() : cells);
			if (!row.applicationId().isEmpty() || !row.company().isEmpty()) {
				rows.add(row);
			}
		}
		return rows;
	}

	/** Updates the Status cell (column E) of the given 1-based row. */
	public void updateStatus(String accessToken, String spreadsheetId, int rowNumber, ApplicationStatus status) {
		restClient.put()
			.uri(b -> b.path("/{id}/values/{range}")
				.queryParam("valueInputOption", "USER_ENTERED")
				.build(spreadsheetId, "E" + rowNumber))
			.headers(h -> h.setBearerAuth(accessToken))
			.contentType(MediaType.APPLICATION_JSON)
			.body(Map.of("values", List.of(List.of(status.name()))))
			.retrieve()
			.toBodilessEntity();
	}

	record ValueRange(String range, String majorDimension, List<List<Object>> values) {
	}

}
