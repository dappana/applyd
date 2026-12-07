package com.example.demo.drive;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * Thin client for the Google Drive REST API v3. Every method takes the caller's Google access token.
 */
@Service
public class GoogleDriveService {

	public static final String FOLDER_MIME_TYPE = "application/vnd.google-apps.folder";

	public static final String DOCUMENT_MIME_TYPE = "application/vnd.google-apps.document";

	public static final String SPREADSHEET_MIME_TYPE = "application/vnd.google-apps.spreadsheet";

	private static final String FILE_FIELDS = "id,name,mimeType,webViewLink";

	private final RestClient restClient = RestClient.builder().baseUrl("https://www.googleapis.com").build();

	private final MarkdownConverter markdownConverter;

	public GoogleDriveService(MarkdownConverter markdownConverter) {
		this.markdownConverter = markdownConverter;
	}

	public DriveFile createFolder(String accessToken, String name, String parentId) {
		return createFile(accessToken, name, FOLDER_MIME_TYPE, parentId);
	}

	/** Creates an empty file (folder, Sheet, Doc...) with metadata only. */
	public DriveFile createFile(String accessToken, String name, String mimeType, String parentId) {
		return restClient.post()
			.uri(b -> b.path("/drive/v3/files").queryParam("fields", "{fields}").build(FILE_FIELDS))
			.headers(h -> h.setBearerAuth(accessToken))
			.contentType(MediaType.APPLICATION_JSON)
			.body(metadata(name, mimeType, parentId))
			.retrieve()
			.body(DriveFile.class);
	}

	/**
	 * Converts Markdown to HTML and uploads it with a Google Docs target MIME type, so Drive converts it into an
	 * editable native Google Doc.
	 */
	public DriveFile uploadMarkdownAsGoogleDoc(String accessToken, String name, String markdown, String parentId) {
		String html = markdownConverter.toHtmlDocument(markdown);
		String boundary = "jobtracker_" + UUID.randomUUID().toString().replace("-", "");
		String body = "--" + boundary + "\r\n"
				+ "Content-Type: application/json; charset=UTF-8\r\n\r\n"
				+ JsonWriter.write(metadata(name, DOCUMENT_MIME_TYPE, parentId)) + "\r\n"
				+ "--" + boundary + "\r\n"
				+ "Content-Type: text/html; charset=UTF-8\r\n\r\n"
				+ html + "\r\n"
				+ "--" + boundary + "--\r\n";

		return restClient.post()
			.uri(b -> b.path("/upload/drive/v3/files")
				.queryParam("uploadType", "multipart")
				.queryParam("fields", "{fields}")
				.build(FILE_FIELDS))
			.headers(h -> h.setBearerAuth(accessToken))
			.contentType(MediaType.parseMediaType("multipart/related; boundary=" + boundary))
			.body(body.getBytes(StandardCharsets.UTF_8))
			.retrieve()
			.body(DriveFile.class);
	}

	/** Lists the non-trashed direct children of a folder. */
	public List<DriveFile> listChildren(String accessToken, String folderId) {
		String query = "'" + escapeQueryLiteral(folderId) + "' in parents and trashed = false";
		FileList list = restClient.get()
			.uri(b -> b.path("/drive/v3/files")
				.queryParam("q", "{q}")
				.queryParam("fields", "{fields}")
				.queryParam("pageSize", 100)
				.build(query, "files(" + FILE_FIELDS + ")"))
			.headers(h -> h.setBearerAuth(accessToken))
			.retrieve()
			.body(FileList.class);
		return list == null || list.files() == null ? List.of() : list.files();
	}

	/** Exports a native Google Doc as plain text. */
	public String exportAsPlainText(String accessToken, String fileId) {
		byte[] bytes = restClient.get()
			.uri(b -> b.path("/drive/v3/files/{fileId}/export").queryParam("mimeType", "text/plain").build(fileId))
			.headers(h -> h.setBearerAuth(accessToken))
			.retrieve()
			.body(byte[].class);
		String text = bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
		// Google prefixes plain-text exports with a UTF-8 byte order mark.
		return text.startsWith("﻿") ? text.substring(1) : text;
	}

	private static Map<String, Object> metadata(String name, String mimeType, String parentId) {
		Map<String, Object> metadata = new LinkedHashMap<>();
		metadata.put("name", name);
		metadata.put("mimeType", mimeType);
		if (parentId != null) {
			metadata.put("parents", List.of(parentId));
		}
		return metadata;
	}

	private static String escapeQueryLiteral(String value) {
		return value.replace("\\", "\\\\").replace("'", "\\'");
	}

	record FileList(List<DriveFile> files) {
	}

}
