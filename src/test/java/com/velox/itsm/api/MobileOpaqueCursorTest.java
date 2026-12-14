package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.velox.itsm.api.MobileOpaqueCursor.CursorBinding;

class MobileOpaqueCursorTest {

	private final MobileOpaqueCursor cursors = new MobileOpaqueCursor("ZVXmpqcVL998EIBFXxGYtkpSJDFGFFjco12zP3/JotU=");

	@Test
	void roundTripsUrlSafeBoundCursorWithinLengthBounds() {
		CursorBinding binding = CursorBinding.forAssignOptions("Alpha", 42, "project", 84, 71, "ravi");
		String token = cursors.encode(12345, binding);

		assertTrue(token.length() >= 12 && token.length() <= 128, "Length was " + token.length());
		assertTrue(token.matches("^[A-Za-z0-9_.-]+$"), "Cursor must be URL-safe: " + token);
		assertEquals(Integer.valueOf(12345), cursors.decode(token, binding));
		assertNull(cursors.decode(null, binding));
		assertNull(cursors.decode("   ", binding));
	}

	@Test
	void rejectsTamperedOrOutOfScopeCursors() {
		CursorBinding alphaTeam = CursorBinding.forProjectTeam("Alpha", 21, 84);
		String token = cursors.encode(42, alphaTeam);

		// Different company, actor, project, task, assignee, or query must fail
		assertInvalid(token, CursorBinding.forProjectTeam("Beta", 21, 84));
		assertInvalid(token, CursorBinding.forProjectTeam("Alpha", 99, 84));
		assertInvalid(token, CursorBinding.forProjectTeam("Alpha", 21, 85));
		assertInvalid(token, CursorBinding.forProjectTasks("Alpha", 21, 84, 42, null));

		CursorBinding tasksWithFilter = CursorBinding.forProjectTasks("Alpha", 21, 84, 42, "launch");
		String taskToken = cursors.encode(71, tasksWithFilter);
		assertInvalid(taskToken, CursorBinding.forProjectTasks("Alpha", 21, 84, 43, "launch"));
		assertInvalid(taskToken, CursorBinding.forProjectTasks("Alpha", 21, 84, 42, "other"));

		// Malformed or tampered tokens must fail
		assertInvalid("12345", alphaTeam);
		assertInvalid("v1_short", alphaTeam);
		char flipped = token.charAt(token.length() - 1) == 'A' ? 'B' : 'A';
		assertInvalid(token.substring(0, token.length() - 1) + flipped, alphaTeam);
	}

	private void assertInvalid(String rawCursor, CursorBinding binding) {
		MobileApiException ex = assertThrows(MobileApiException.class,
				() -> cursors.decode(rawCursor, binding));
		assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
		assertEquals("invalid_cursor", ex.getErrorCode());
	}
}
