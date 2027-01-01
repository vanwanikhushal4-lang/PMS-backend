package com.velox.itsm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.velox.itsm.api.MobileHierarchyResolver.DirectoryGraph;
import com.velox.itsm.api.MobileHierarchyResolver.HierarchyPage;
import com.velox.itsm.api.MobileHierarchyResolver.ScopeResult;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.loginmaster;

class MobileHierarchyResolverTest {

	private final MobileHierarchyResolver resolver = new MobileHierarchyResolver();

	@Test
	void directoryScopeRespectsMdPmLeadAndEmployeeVisibilityWithoutLeakingHiddenParents() {
		List<loginmaster> users = List.of(
				emp(1, "Alpha", "Aarav MD", "MD", "Executive", null),
				emp(17, "Alpha", "Aarohi Patel", "Project Manager", "Marketing", "1"),
				emp(21, "Alpha", "Sana Roy", "Team Lead", "Marketing", "17"),
				emp(42, "Alpha", "Ravi Shah", "Analyst", "Marketing", "21"),
				emp(43, "Alpha", "Neha Verma", "Analyst", "Marketing", "21"),
				emp(55, "Alpha", "Karan Sales", "Developer", "Sales", "17"),
				emp(99, "Beta", "Beta MD", "MD", "Executive", null));

		MobileProjectApiState project84 = new MobileProjectApiState();
		project84.setProjectSrNo(84);
		project84.setCompany("Alpha");
		project84.setProjectManagerLoginId(17);
		project84.setTeamLeadLoginId(21);

		DirectoryGraph graph = resolver.buildGraph("Alpha", users);
		assertFalse(graph.collectSubtree(1).contains(99), "Cross-company employee must be excluded");

		// MD sees company-wide active Alpha employees
		ScopeResult mdScope = resolver.resolveDirectoryScope(users.get(0), graph, List.of(project84), Map.of());
		assertEquals("company", mdScope.scope);
		assertEquals(Set.of(1, 17, 21, 42, 43, 55), mdScope.memberIds);

		// Team Lead (21) sees only their team (21, 42, 43) and contextual PM (17) with hidden MD (1) truncated to null
		ScopeResult leadScope = resolver.resolveDirectoryScope(users.get(2), graph, List.of(project84), Map.of());
		assertEquals("team", leadScope.scope);
		assertEquals(Set.of(21, 42, 43), leadScope.memberIds);
		HierarchyPage leadPage = resolver.paginateHierarchy(leadScope, graph, null, 30, 90);
		assertEquals(3, leadPage.total);
		assertEquals(1, leadPage.ancestors.size());
		assertEquals(17, leadPage.ancestors.get(0).get("id"));
		assertNull(leadPage.ancestors.get(0).get("parentId"), "Hidden MD ID must not be leaked");

		// Regular employee (42) sees own team peers (42, 43) and contextual Team Lead (21)
		ScopeResult empScope = resolver.resolveDirectoryScope(users.get(3), graph, List.of(project84), Map.of());
		assertEquals("team", empScope.scope);
		assertEquals(Set.of(42, 43), empScope.memberIds);
		assertEquals(Set.of(42), empScope.visibleTaskAssigneeIds);
		HierarchyPage empPage = resolver.paginateHierarchy(empScope, graph, null, 30, 90);
		assertEquals(2, empPage.total);
		assertEquals(1, empPage.ancestors.size());
		assertEquals(21, empPage.ancestors.get(0).get("id"));
		assertNull(empPage.ancestors.get(0).get("parentId"));
	}

	@Test
	void projectScopeAndEligibleAssigneesEnforceTeamBoundaryAndCycleSafety() {
		List<loginmaster> users = List.of(
				emp(1, "Alpha", "Aarav MD", "MD", "Executive", null),
				emp(17, "Alpha", "Aarohi Patel", "Project Manager", "Marketing", "1"),
				emp(21, "Alpha", "Sana Roy", "Team Lead", "Marketing", "17"),
				emp(42, "Alpha", "Ravi Shah", "Analyst", "Marketing", "21"),
				emp(60, "Alpha", "Sales Lead", "Team Lead", "Sales", "17"),
				emp(61, "Alpha", "Sales Rep", "Executive", "Sales", "60"),
				// Cyclic pair must not hang traversal
				emp(70, "Alpha", "Cycle A", "Developer", "Dev", "71"),
				emp(71, "Alpha", "Cycle B", "Developer", "Dev", "70"),
				// Self-reporting employee must not create self-link
				emp(72, "Alpha", "Self Ref", "Developer", "Dev", "72"));

		MobileProjectApiState project84 = new MobileProjectApiState();
		project84.setProjectSrNo(84);
		project84.setCompany("Alpha");
		project84.setProjectManagerLoginId(17);
		project84.setTeamLeadLoginId(21);

		DirectoryGraph graph = resolver.buildGraph("Alpha", users);

		// MD can assign project 84 tasks to any active company employee regardless of role/team
		TreeSet<Integer> mdEligible = resolver.resolveEligibleProjectAssignees(users.get(0), project84, graph);
		assertEquals(graph.activeById.keySet(), mdEligible);
		// Eligible assignees for Team Lead 21 on project 84 are strictly team under Lead 21 (42), not Sales (61) or Lead (21)
		TreeSet<Integer> eligible = resolver.resolveEligibleProjectAssignees(users.get(2), project84, graph);
		assertEquals(Set.of(42), eligible);
		// Outsider (Sales Lead 60) has zero assignment eligibility on project 84
		assertTrue(resolver.resolveEligibleProjectAssignees(users.get(4), project84, graph).isEmpty());

		// Project 84 team page for PM (17): ancestors=[17 (parentId=null)], items=[21 (parentId=17), 42 (parentId=21)]
		ScopeResult projectScope = resolver.resolveProjectScope(users.get(1), project84, graph, List.of(42));
		HierarchyPage page = resolver.paginateHierarchy(projectScope, graph, null, 30, 90);
		assertEquals("project", page.scope);
		assertEquals(2, page.total);
		assertEquals(1, page.ancestors.size());
		assertEquals(17, page.ancestors.get(0).get("id"));
		assertNull(page.ancestors.get(0).get("parentId"));
		assertEquals(21, page.items.get(0).get("id"));
		assertEquals(17, page.items.get(0).get("parentId"));
		assertEquals(42, page.items.get(1).get("id"));
		assertEquals(21, page.items.get(1).get("parentId"));

		// Cycle & self-link pagination safety
		ScopeResult mdScope = resolver.resolveDirectoryScope(users.get(0), graph, List.of(project84), Map.of());
		HierarchyPage mdPage = resolver.paginateHierarchy(mdScope, graph, null, 30, 90);
		assertEquals(9, mdPage.total);
		assertTrue(mdPage.ancestors.isEmpty(), "All visible nodes on page must not duplicate into ancestors");
		Map<Integer, Object> byId = new HashMap<>();
		for (Map<String, Object> item : mdPage.items) {
			byId.put((Integer) item.get("id"), item.get("parentId"));
		}
		assertNull(byId.get(72), "Self-link must be normalized to null");
	}

	@Test
	void paginationCapsItemsAt30AndExcludesAncestorsFromTotal() {
		List<loginmaster> users = new ArrayList<>();
		users.add(emp(1, "Alpha", "MD", "MD", "Exec", null));
		users.add(emp(2, "Alpha", "Lead", "Team Lead", "Eng", "1"));
		for (int id = 10; id < 45; id++) {
			users.add(emp(id, "Alpha", "Dev " + id, "Developer", "Eng", "2"));
		}
		DirectoryGraph graph = resolver.buildGraph("Alpha", users);
		ScopeResult scope = resolver.resolveDirectoryScope(users.get(1), graph, List.of(), Map.of());
		// Lead (2) + 35 devs = 36 total items; page 1 returns 30 items and nextLastId != null
		HierarchyPage page1 = resolver.paginateHierarchy(scope, graph, null, 30, 90);
		assertEquals(36, page1.total);
		assertEquals(30, page1.items.size());
		assertNotNullAndGreaterThanZero(page1.nextLastId);
		assertEquals(1, page1.ancestors.size());
		assertEquals(1, page1.ancestors.get(0).get("id"));

		HierarchyPage page2 = resolver.paginateHierarchy(scope, graph, page1.nextLastId, 30, 90);
		assertEquals(36, page2.total);
		assertEquals(6, page2.items.size());
		assertNull(page2.nextLastId);
	}

	private static void assertNotNullAndGreaterThanZero(Integer val) {
		assertTrue(val != null && val > 0);
	}

	private static loginmaster emp(int id, String company, String name, String role, String dept, String managerId) {
		loginmaster lm = new loginmaster();
		lm.setLOGINID(id);
		lm.setCOMPANY(company);
		lm.setUSERNAME("user" + id);
		lm.setFULL_NAME(name);
		lm.setROLE_TYPE(role);
		lm.setDESIGNATION(role);
		lm.setDEPARTMENT(dept);
		lm.setACTIVE_STATUS("true");
		lm.setREPORTING_TO_MANAGER(managerId);
		return lm;
	}
}
