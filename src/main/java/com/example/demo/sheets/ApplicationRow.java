package com.example.demo.sheets;

import java.util.List;

/**
 * One row of the "Job Applications Tracker" sheet.
 *
 * @param rowNumber the 1-based sheet row number (row 1 is the header)
 */
public record ApplicationRow(int rowNumber, String applicationId, String company, String position,
		String dateApplied, String status, String folderId, String folderLink) {

	public static final List<Object> HEADER = List.of("Application ID", "Company", "Position", "Date Applied",
			"Status", "Folder ID", "Folder Link");

	/** Builds a row from the cells returned by the Sheets API; trailing empty cells may be omitted by Google. */
	static ApplicationRow fromCells(int rowNumber, List<?> cells) {
		return new ApplicationRow(rowNumber, cell(cells, 0), cell(cells, 1), cell(cells, 2), cell(cells, 3),
				cell(cells, 4), cell(cells, 5), cell(cells, 6));
	}

	List<Object> toCells() {
		return List.of(applicationId, company, position, dateApplied, status, folderId, folderLink);
	}

	private static String cell(List<?> cells, int index) {
		if (index >= cells.size() || cells.get(index) == null) {
			return "";
		}
		return cells.get(index).toString().trim();
	}

}
