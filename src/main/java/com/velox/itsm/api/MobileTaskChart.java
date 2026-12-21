package com.velox.itsm.api;

import static com.velox.itsm.api.MobileApiResponses.nonEmptyOr;
import static com.velox.itsm.api.MobileApiResponses.trim;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.velox.itsm.api.MobileHierarchyResolver.DirectoryGraph;
import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.TlMaster;
import com.velox.itsm.model.loginmaster;

/** Projects the current company reporting lines onto the three levels shown in Task Chart. */
final class MobileTaskChart {

	private static final Set<String> LEAD_TITLES = Set.of("team lead", "team leader",
			"jr team lead", "jr team leader", "sr team lead", "sr team leader");
	private static final String MANAGER = "manager";
	private static final String LEAD = "lead";
	private static final String EMPLOYEE = "employee";

	private final DirectoryGraph graph;
	private final Map<Integer, String> roles = new HashMap<>();
	private final Map<Integer, Set<Integer>> projectManagersByLead = new HashMap<>();
	private final Map<Integer, Set<Integer>> teamLeadsByEmployee = new HashMap<>();
	private final Map<Integer, Map<String, Integer>> countsByPerson = new HashMap<>();
	private final Map<String, Integer> unassigned = emptyCounts();

	MobileTaskChart(DirectoryGraph graph, List<MobileProjectApiState> projects) {
		this.graph = graph;
		for (loginmaster employee : graph.activeById.values()) {
			String role = title(employee.getROLE_TYPE());
			String designation = title(employee.getDESIGNATION());
			roles.put(employee.getLOGINID(), "project manager".equals(role) || "project manager".equals(designation)
					? MANAGER : LEAD_TITLES.contains(role) || LEAD_TITLES.contains(designation) ? LEAD : EMPLOYEE);
		}
		for (MobileProjectApiState project : projects) {
			if (!graph.company.equalsIgnoreCase(trim(project.getCompany()))) continue;
			int manager = project.getProjectManagerLoginId();
			Integer lead = project.getTeamLeadLoginId();
			if (roles.containsKey(manager)) roles.put(manager, MANAGER);
			if (lead != null && EMPLOYEE.equals(roles.get(lead))) roles.put(lead, LEAD);
			if (lead != null && lead != manager && roles.containsKey(manager)) {
				projectManagersByLead.computeIfAbsent(lead, unused -> new HashSet<>()).add(manager);
			}
		}
	}

	/** Legacy Team Master stores names. Only globally unique, active company users may supply an edge. */
	void addLegacyTeams(List<TlMaster> teams, Map<String, Integer> uniqueCompanyPeople) {
		for (TlMaster team : teams) {
			Integer manager = uniqueCompanyPeople.get(chartName(team.getImplementerName()));
			Integer lead = uniqueCompanyPeople.get(chartName(team.getTeam_Leader()));
			Integer employee = uniqueCompanyPeople.get(chartName(team.getDeveloper()));
			if (manager != null) roles.put(manager, MANAGER);
			if (lead != null && EMPLOYEE.equals(roles.get(lead))) roles.put(lead, LEAD);
			addCandidate(projectManagersByLead, lead, manager);
			addCandidate(teamLeadsByEmployee, employee,
					chartName(team.getTeam_Leader()).isEmpty() ? manager : lead);
		}
	}

	private void addCandidate(Map<Integer, Set<Integer>> map, Integer person, Integer parent) {
		if (person != null && parent != null && !person.equals(parent)
				&& roles.containsKey(person) && roles.containsKey(parent)) {
			map.computeIfAbsent(person, unused -> new HashSet<>()).add(parent);
		}
	}

	void countTask(Integer assignee, String status) {
		Map<String, Integer> counts = assignee != null && roles.containsKey(assignee)
				? countsByPerson.computeIfAbsent(assignee, unused -> emptyCounts()) : unassigned;
		counts.computeIfPresent(status, (key, value) -> value + 1);
	}

	List<Map<String, Object>> people() {
		List<Map<String, Object>> result = new ArrayList<>();
		for (loginmaster employee : graph.activeById.values()) {
			int id = employee.getLOGINID();
			String role = roles.get(id);
			Integer parent = parent(id, role);
			Map<String, Integer> counts = countsByPerson.get(id);
			if (EMPLOYEE.equals(role) && parent == null && counts == null) continue;
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", id);
			row.put("parentId", parent);
			row.put("name", nonEmptyOr(employee.getFULL_NAME(), trim(employee.getUSERNAME())));
			row.put("kind", role);
			row.put("counts", counts == null ? emptyCounts() : counts);
			result.add(row);
		}
		return result;
	}

	Map<String, Integer> unassigned() {
		return unassigned;
	}

	private Integer parent(int id, String role) {
		if (MANAGER.equals(role)) return null;
		Set<Integer> seen = new HashSet<>();
		seen.add(id);
		Integer ancestor = graph.managerById.get(id);
		while (ancestor != null && seen.add(ancestor)) {
			String ancestorRole = roles.get(ancestor);
			if (MANAGER.equals(ancestorRole) || (EMPLOYEE.equals(role) && LEAD.equals(ancestorRole))) return ancestor;
			ancestor = graph.managerById.get(ancestor);
		}
		Set<Integer> candidates = LEAD.equals(role) ? projectManagersByLead.getOrDefault(id, Set.of())
				: teamLeadsByEmployee.getOrDefault(id, Set.of());
		if (candidates.size() != 1) return null;
		Integer candidate = candidates.iterator().next();
		String candidateRole = roles.get(candidate);
		return MANAGER.equals(candidateRole) || (EMPLOYEE.equals(role) && LEAD.equals(candidateRole)) ? candidate : null;
	}

	private static Map<String, Integer> emptyCounts() {
		return new LinkedHashMap<>(Map.of("completed", 0, "inProgress", 0, "delayed", 0, "other", 0));
	}

	private static String title(String value) {
		return trim(value).toLowerCase(Locale.ROOT).replaceAll("[\\s_.-]+", " ").trim();
	}

	static String chartName(String value) {
		String name = trim(value).toLowerCase(Locale.ROOT);
		return Set.of("na", "n/a", "null", "-- please select --").contains(name) ? "" : name;
	}
}
