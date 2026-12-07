package dev.dappana.applyd.drive;

import java.util.List;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.stereotype.Component;

/**
 * Converts LLM-authored Markdown into an HTML document that Google Drive can import as a native Google Doc.
 */
@Component
public class MarkdownConverter {

	private final Parser parser;

	private final HtmlRenderer renderer;

	public MarkdownConverter() {
		List<Extension> extensions = List.of(TablesExtension.create());
		this.parser = Parser.builder().extensions(extensions).build();
		// Raw HTML in the Markdown is escaped rather than passed through, and unsafe link URLs are neutralised.
		this.renderer = HtmlRenderer.builder().extensions(extensions).escapeHtml(true).sanitizeUrls(true).build();
	}

	public String toHtmlDocument(String markdown) {
		String body = renderer.render(parser.parse(markdown == null ? "" : markdown));
		return "<html><head><meta charset=\"utf-8\"></head><body>" + body + "</body></html>";
	}

}
