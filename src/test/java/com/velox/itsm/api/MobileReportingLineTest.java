package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.velox.itsm.model.loginmaster;

class MobileReportingLineTest {
	@Test
	void stableEmployeeIdTakesPriorityOverUsernameAndStaysInCompany() {
		loginmaster employee = employee(100, "dev", "Company A", "True");
		loginmaster manager = employee(42, "lead", "Company A", "True");
		loginmaster otherEmployee = employee(7, "42", "Company A", "True");
		loginmaster outsideCompany = employee(9, "external", "Company B", "True");
		List<loginmaster> directory = Arrays.asList(employee, otherEmployee, manager, outsideCompany);

		employee.setREPORTING_TO_MANAGER("42");
		assertSame(manager, MobileReportingLine.resolveManager(employee, directory));
		employee.setREPORTING_TO_MANAGER("external");
		assertNull(MobileReportingLine.resolveManager(employee, directory));
	}

	@Test
	void onlyAnUnambiguousActiveManagerCanReceiveAnEscalation() {
		loginmaster employee = employee(100, "dev", "Company A", "True");
		loginmaster manager = employee(42, "lead", "Company A", "Active");
		loginmaster duplicate = employee(43, "lead", "Company A", "False");
		employee.setREPORTING_TO_MANAGER("lead");
		assertSame(manager, MobileReportingLine.resolveManager(employee, Arrays.asList(employee, manager)));
		assertNull(MobileReportingLine.resolveManager(employee, Arrays.asList(employee, manager, duplicate)));
		employee.setREPORTING_TO_MANAGER("43");
		assertNull(MobileReportingLine.resolveManager(employee, Arrays.asList(employee, duplicate)));
		employee.setREPORTING_TO_MANAGER("Display Name");
		assertNull(MobileReportingLine.resolveManager(employee, Arrays.asList(employee, manager)));
	}

	@Test
	void notificationDeadlineIsUtcAndRequiresAnExplicitOffset() {
		assertEquals(LocalDateTime.of(2027, 1, 1, 6, 30),
				MobileOverdueNotificationService.parseDeadline("2027-01-01T12:00:00+05:30"));
		assertNull(MobileOverdueNotificationService.parseDeadline("2027-01-01"));
		assertNull(MobileOverdueNotificationService.parseDeadline("2027-01-01T12:00:00"));
	}

	private loginmaster employee(int id, String username, String company, String status) {
		loginmaster employee = new loginmaster();
		employee.setLOGINID(id);
		employee.setUSERNAME(username);
		employee.setCOMPANY(company);
		employee.setACTIVE_STATUS(status);
		employee.setFULL_NAME("Display Name");
		return employee;
	}
}
