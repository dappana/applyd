package dev.dappana.applyd.drive;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownConverterTest {

	private final MarkdownConverter converter = new MarkdownConverter();

	@Test
	void wrapsRenderedMarkdownInHtmlDocument() {
		String html = converter.toHtmlDocument("# Jane Doe\n\n- **Java** expert\n\n| A | B |\n|---|---|\n| 1 | 2 |\n");

		assertThat(html).startsWith("<html>").endsWith("</body></html>");
		assertThat(html).contains("<h1>Jane Doe</h1>", "<strong>Java</strong>", "<table>", "<td>1</td>");
	}

	@Test
	void escapesRawHtmlAndUnsafeLinks() {
		String html = converter.toHtmlDocument("<script>alert(1)</script>\n\n[x](javascript:alert(1))");

		assertThat(html).doesNotContain("<script>").doesNotContain("javascript:");
	}

	@Test
	void jsonWriterEscapesMetadata() {
		String json = JsonWriter.write(Map.of("name", "Resume_\"Acme\"\\Co\n", "parents", List.of("abc")));

		assertThat(json).contains("\"Resume_\\\"Acme\\\"\\\\Co\\n\"").contains("[\"abc\"]");
	}

}
