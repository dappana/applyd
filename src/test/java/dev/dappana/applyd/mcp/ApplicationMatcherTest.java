package dev.dappana.applyd.mcp;

import java.util.List;

import dev.dappana.applyd.sheets.ApplicationRow;
import dev.dappana.applyd.sheets.ApplicationStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationMatcherTest {

	private static final List<ApplicationRow> ROWS = List.of(
			new ApplicationRow(2, "aaaa1111", "Acme", "Engineer", "2026-01-01", "APPLIED", "f1", "l1"),
			new ApplicationRow(3, "bbbb2222", "Acme Robotics", "Engineer", "2026-01-02", "APPLIED", "f2", "l2"),
			new ApplicationRow(4, "cccc3333", "Globex", "Engineer", "2026-01-03", "APPLIED", "f3", "l3"),
			new ApplicationRow(5, "dddd4444", "Globex", "Manager", "2026-01-04", "OFFER", "f4", "l4"));

	@Test
	void findsByApplicationIdCaseInsensitively() {
		assertThat(ApplicationMatcher.findOne(ROWS, "CCCC3333", null).rowNumber()).isEqualTo(4);
	}

	@Test
	void prefersExactCompanyMatchOverPartial() {
		assertThat(ApplicationMatcher.findOne(ROWS, null, " acme ").applicationId()).isEqualTo("aaaa1111");
		assertThat(ApplicationMatcher.findOne(ROWS, null, "robot").applicationId()).isEqualTo("bbbb2222");
	}

	@Test
	void refusesToGuessBetweenSeveralApplications() {
		assertThatThrownBy(() -> ApplicationMatcher.findOne(ROWS, null, "Globex"))
			.hasMessageContaining("Multiple applications")
			.hasMessageContaining("cccc3333")
			.hasMessageContaining("dddd4444");
	}

	@Test
	void reportsMissingApplications() {
		assertThatThrownBy(() -> ApplicationMatcher.findOne(ROWS, "zzzz", null)).hasMessageContaining("No application");
		assertThatThrownBy(() -> ApplicationMatcher.findOne(ROWS, null, "Initech")).hasMessageContaining("No application");
		assertThatThrownBy(() -> ApplicationMatcher.findOne(ROWS, null, " ")).hasMessageContaining("Provide either");
	}

	@Test
	void parsesStatusesLeniently() {
		assertThat(ApplicationStatus.parse(" interviewing ")).isEqualTo(ApplicationStatus.INTERVIEWING);
		assertThatThrownBy(() -> ApplicationStatus.parse("=HYPERLINK(\"x\")")).hasMessageContaining("Use one of");
	}

	@Test
	void sanitizesFileNames() {
		assertThat(ApplydMcpTools.sanitizeFileName("A/B\\C\n  D")).isEqualTo("A B C D");
	}

}
