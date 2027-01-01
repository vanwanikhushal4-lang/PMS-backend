package com.velox.itsm.api;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.springframework.stereotype.Component;

import com.velox.itsm.model.MobileProjectApiState;
import com.velox.itsm.model.loginmaster;

/**
 * Pure, cycle-safe hierarchy and scope resolver for company directories,
 * project teams, project task visibility, and scoped assignee choices.
 */
@Component
public class MobileHierarchyResolver {

	static final int DEFAULT_PAGE_SIZE = 30;
	static final int MAX_ANCESTORS = 90;

	public DirectoryGraph buildGraph(String company, List<loginmaster> rawDirectory) {
		String targetCompany = trim(company);
		TreeMap<Integer, loginmaster> activeById = new TreeMap<>();
		if (rawDirectory != null) {
			for (loginmaster emp : rawDirectory) {
				if (emp == null || emp.getLOGINID() <= 0) continue;
				if (!targetCompany.isEmpty() && !targetCompany.equalsIgnoreCase(trim(emp.getCOMPANY()))) continue;
				if (!MobileReportingLine.isActive(emp)) continue;
				activeById.put(emp.getLOGINID(), emp);
			}
		}

		List<loginmaster> activeList = new ArrayList<>(activeById.values());
		Map<Integer, Integer> managerById = new HashMap<>();
		Map<Integer, List<Integer>> directReportsById = new HashMap<>();
		for (loginmaster emp : activeList) {
			loginmaster manager = MobileReportingLine.resolveManager(emp, activeList);
			if (manager != null && manager.getLOGINID() != emp.getLOGINID()
					&& activeById.containsKey(manager.getLOGINID())) {
				managerById.put(emp.getLOGINID(), manager.getLOGINID());
				directReportsById.computeIfAbsent(manager.getLOGINID(), k -> new ArrayList<>())
						.add(emp.getLOGINID());
			}
		}
		for (List<Integer> reports : directReportsById.values()) {
			Collections.sort(reports);
		}
		return new DirectoryGraph(targetCompany, activeById, managerById, directReportsById);
	}

	public ScopeResult resolveDirectoryScope(
			loginmaster actor,
			DirectoryGraph graph,
			List<MobileProjectApiState> companyProjects,
			Map<Integer, Set<Integer>> projectAssigneeIdsByProject) {
		if (actor == null || !graph.activeById.containsKey(actor.getLOGINID())) {
			return ScopeResult.empty("team");
		}
		int actorId = actor.getLOGINID();
		String role = trim(actor.getROLE_TYPE());

		if ("MD".equalsIgnoreCase(role)) {
			TreeSet<Integer> allMembers = new TreeSet<>(graph.activeById.keySet());
			return new ScopeResult("company", allMembers, Collections.emptySet(),
					new HashMap<>(graph.managerById), allMembers);
		}

		List<MobileProjectApiState> projects = companyProjects == null
				? Collections.emptyList()
				: companyProjects;
		Map<Integer, Set<Integer>> assigneesMap = projectAssigneeIdsByProject == null
				? Collections.emptyMap()
				: projectAssigneeIdsByProject;

		boolean managesProjects = false;
		boolean leadsProjects = false;
		for (MobileProjectApiState project : projects) {
			if (project == null) continue;
			if (project.getProjectManagerLoginId() == actorId) {
				managesProjects = true;
			}
			if (project.getTeamLeadLoginId() != null && project.getTeamLeadLoginId() == actorId) {
				leadsProjects = true;
			}
		}

		if ("Project Manager".equalsIgnoreCase(role) || "Head_Projects".equalsIgnoreCase(role) || managesProjects) {
			TreeSet<Integer> members = new TreeSet<>();
			members.add(actorId);
			members.addAll(graph.collectSubtree(actorId));
			for (MobileProjectApiState project : projects) {
				if (project == null || project.getProjectManagerLoginId() != actorId) continue;
				Integer leadId = project.getTeamLeadLoginId();
				if (leadId != null && graph.activeById.containsKey(leadId)) {
					members.add(leadId);
					members.addAll(graph.collectSubtree(leadId));
				}
				for (Integer assigneeId : assigneesMap.getOrDefault(project.getProjectSrNo(), Collections.emptySet())) {
					if (graph.activeById.containsKey(assigneeId)) {
						members.add(assigneeId);
					}
				}
			}
			Set<Integer> ancestors = new LinkedHashSet<>();
			Integer managerId = graph.managerById.get(actorId);
			if (managerId != null && !members.contains(managerId)) {
				ancestors.add(managerId);
			}
			return new ScopeResult("managed", members, ancestors, new HashMap<>(graph.managerById), members);
		}

		boolean hasDirectReports = !graph.directReportsById.getOrDefault(actorId, Collections.emptyList()).isEmpty();
		if ("Team Lead".equalsIgnoreCase(role) || leadsProjects || hasDirectReports) {
			TreeSet<Integer> members = new TreeSet<>();
			members.add(actorId);
			members.addAll(graph.collectSubtree(actorId));
			Set<Integer> ancestors = new LinkedHashSet<>();
			Integer managerId = graph.managerById.get(actorId);
			if (managerId != null && !members.contains(managerId)) {
				ancestors.add(managerId);
			}
			for (MobileProjectApiState project : projects) {
				if (project == null || project.getTeamLeadLoginId() == null
						|| project.getTeamLeadLoginId() != actorId) {
					continue;
				}
				for (Integer assigneeId : assigneesMap.getOrDefault(project.getProjectSrNo(), Collections.emptySet())) {
					if (graph.activeById.containsKey(assigneeId)) {
						members.add(assigneeId);
					}
				}
				int pmId = project.getProjectManagerLoginId();
				if (graph.activeById.containsKey(pmId) && !members.contains(pmId)) {
					ancestors.add(pmId);
				}
			}
			return new ScopeResult("team", members, ancestors, new HashMap<>(graph.managerById), members);
		}

		// Regular employee: own reporting team (peers sharing same manager + self), plus project teammates
		TreeSet<Integer> members = new TreeSet<>();
		members.add(actorId);
		Set<Integer> ancestors = new LinkedHashSet<>();
		Integer directManagerId = graph.managerById.get(actorId);
		if (directManagerId != null && graph.activeById.containsKey(directManagerId)) {
			ancestors.add(directManagerId);
			for (Integer peerId : graph.directReportsById.getOrDefault(directManagerId, Collections.emptyList())) {
				if (graph.activeById.containsKey(peerId)) {
					members.add(peerId);
				}
			}
		}
		for (MobileProjectApiState project : projects) {
			if (project == null) continue;
			Set<Integer> projectAssignees = assigneesMap.getOrDefault(project.getProjectSrNo(), Collections.emptySet());
			if (!projectAssignees.contains(actorId)) continue;
			for (Integer colleagueId : projectAssignees) {
				if (graph.activeById.containsKey(colleagueId)
						&& sameTeamInProject(colleagueId, actorId, project, graph)) {
					members.add(colleagueId);
				}
			}
			if (project.getTeamLeadLoginId() != null && graph.activeById.containsKey(project.getTeamLeadLoginId())
					&& !members.contains(project.getTeamLeadLoginId())) {
				ancestors.add(project.getTeamLeadLoginId());
			}
			if (graph.activeById.containsKey(project.getProjectManagerLoginId())
					&& !members.contains(project.getProjectManagerLoginId())) {
				ancestors.add(project.getProjectManagerLoginId());
			}
		}
		return new ScopeResult("team", members, ancestors, new HashMap<>(graph.managerById), Set.of(actorId));
	}

	public ScopeResult resolveProjectScope(
			loginmaster actor,
			MobileProjectApiState project,
			DirectoryGraph graph,
			Collection<Integer> projectTaskAssigneeIds) {
		if (actor == null || project == null || !graph.activeById.containsKey(actor.getLOGINID())) {
			return ScopeResult.empty("project");
		}
		int actorId = actor.getLOGINID();
		String role = trim(actor.getROLE_TYPE());
		Integer pmId = graph.activeById.containsKey(project.getProjectManagerLoginId())
				? project.getProjectManagerLoginId() : null;
		Integer leadId = project.getTeamLeadLoginId() != null
				&& graph.activeById.containsKey(project.getTeamLeadLoginId())
				? project.getTeamLeadLoginId() : null;

		Set<Integer> activeAssignees = new TreeSet<>();
		if (projectTaskAssigneeIds != null) {
			for (Integer assigneeId : projectTaskAssigneeIds) {
				if (assigneeId != null && graph.activeById.containsKey(assigneeId)) {
					activeAssignees.add(assigneeId);
				}
			}
		}

		Map<Integer, Integer> parentMap = buildProjectParentMap(pmId, leadId, activeAssignees, graph);

		if ("MD".equalsIgnoreCase(role)) {
			TreeSet<Integer> members = new TreeSet<>();
			if (leadId != null) {
				members.add(leadId);
				members.addAll(graph.collectSubtree(leadId));
			}
			members.addAll(activeAssignees);
			Set<Integer> ancestors = new LinkedHashSet<>();
			if (pmId != null && !members.contains(pmId)) {
				ancestors.add(pmId);
			}
			TreeSet<Integer> visibleTaskAssignees = new TreeSet<>(activeAssignees);
			if (pmId != null) visibleTaskAssignees.add(pmId);
			if (leadId != null) visibleTaskAssignees.add(leadId);
			return new ScopeResult("project", members, ancestors, parentMap, visibleTaskAssignees);
		}

		if (pmId != null && pmId == actorId) {
			Set<Integer> managed = graph.collectSubtree(actorId);
			TreeSet<Integer> members = new TreeSet<>();
			if (leadId != null) {
				members.add(leadId);
				members.addAll(graph.collectSubtree(leadId));
			}
			for (Integer assigneeId : activeAssignees) {
				if (leadId != null && (assigneeId.equals(leadId) || graph.isInSubtree(leadId, assigneeId))) {
					members.add(assigneeId);
				} else if (managed.contains(assigneeId) || assigneeId == actorId) {
					members.add(assigneeId);
				}
			}
			Set<Integer> ancestors = new LinkedHashSet<>();
			if (!members.contains(pmId)) {
				ancestors.add(pmId);
			}
			TreeSet<Integer> visibleTaskAssignees = new TreeSet<>(members);
			visibleTaskAssignees.add(actorId);
			return new ScopeResult("project", members, ancestors, parentMap, visibleTaskAssignees);
		}

		if (leadId != null && leadId == actorId) {
			Set<Integer> leadSubtree = graph.collectSubtree(leadId);
			TreeSet<Integer> members = new TreeSet<>();
			members.add(leadId);
			members.addAll(leadSubtree);
			for (Integer assigneeId : activeAssignees) {
				if (leadSubtree.contains(assigneeId) || assigneeId == actorId) {
					members.add(assigneeId);
				}
			}
			Set<Integer> ancestors = new LinkedHashSet<>();
			if (pmId != null && !members.contains(pmId)) {
				ancestors.add(pmId);
			}
			return new ScopeResult("project", members, ancestors, parentMap, new TreeSet<>(members));
		}

		// Regular employee in project: only visible if assigned to a task in this project (or in lead's team)
		boolean isParticipant = activeAssignees.contains(actorId)
				|| (leadId != null && graph.isInSubtree(leadId, actorId));
		if (!isParticipant) {
			return ScopeResult.empty("project");
		}
		TreeSet<Integer> members = new TreeSet<>();
		members.add(actorId);
		if (leadId != null && graph.isInSubtree(leadId, actorId)) {
			members.addAll(graph.collectSubtree(leadId));
		} else {
			Integer directManager = graph.managerById.get(actorId);
			if (directManager != null) {
				for (Integer peerId : graph.directReportsById.getOrDefault(directManager, Collections.emptyList())) {
					if (activeAssignees.contains(peerId)) {
						members.add(peerId);
					}
				}
			}
		}
		Set<Integer> ancestors = new LinkedHashSet<>();
		if (leadId != null && !members.contains(leadId)) {
			ancestors.add(leadId);
		}
		if (pmId != null && !members.contains(pmId)) {
			ancestors.add(pmId);
		}
		return new ScopeResult("project", members, ancestors, parentMap, Set.of(actorId));
	}

	/**
	 * Resolves the eligible assignee IDs for creating or reassigning a task in a project.
	 * Enforces both the actor's authority over the project and the target team boundary.
	 */
	public TreeSet<Integer> resolveEligibleProjectAssignees(
			loginmaster actor,
			MobileProjectApiState project,
			DirectoryGraph graph) {
		TreeSet<Integer> eligible = new TreeSet<>();
		if (actor == null || project == null || !graph.activeById.containsKey(actor.getLOGINID())) {
			return eligible;
		}
		int actorId = actor.getLOGINID();
		String role = trim(actor.getROLE_TYPE());
		if ("MD".equalsIgnoreCase(role)) {
			eligible.addAll(graph.activeById.keySet());
			return eligible;
		}
		boolean isAdmin = "Admin".equalsIgnoreCase(role);
		boolean isPm = project.getProjectManagerLoginId() == actorId;
		boolean isLead = project.getTeamLeadLoginId() != null && project.getTeamLeadLoginId() == actorId;

		if (!isAdmin && !isPm && !isLead) {
			return eligible;
		}
		Integer leadId = project.getTeamLeadLoginId();
		if (leadId != null && graph.activeById.containsKey(leadId)) {
			for (Integer memberId : graph.collectSubtree(leadId)) {
				if (!memberId.equals(leadId)) {
					eligible.add(memberId);
				}
			}
			return eligible;
		}
		if ((isAdmin || isPm) && graph.activeById.containsKey(project.getProjectManagerLoginId())) {
			for (Integer memberId : graph.collectSubtree(project.getProjectManagerLoginId())) {
				if (memberId != project.getProjectManagerLoginId()) {
					eligible.add(memberId);
				}
			}
		}
		return eligible;
	}

	/**
	 * Paginates visible members (`items` up to pageSize), collects only required visible
	 * contextual ancestors (`ancestors` up to maxAncestors without duplicating `items`),
	 * and sets `parentId = null` whenever a parent is hidden or cyclic.
	 */
	public HierarchyPage paginateHierarchy(
			ScopeResult scope,
			DirectoryGraph graph,
			Integer afterId,
			int requestedPageSize,
			int requestedMaxAncestors) {
		return paginateHierarchy(scope, graph, afterId, requestedPageSize, requestedMaxAncestors, null);
	}

	public HierarchyPage paginateHierarchy(
			ScopeResult scope,
			DirectoryGraph graph,
			Integer afterId,
			int requestedPageSize,
			int requestedMaxAncestors,
			String queryFilter) {
		int pageSize = Math.max(1, Math.min(requestedPageSize, DEFAULT_PAGE_SIZE));
		int maxAncestors = Math.max(0, Math.min(requestedMaxAncestors, MAX_ANCESTORS));
		String lowerQuery = trim(queryFilter).toLowerCase(Locale.ROOT);

		List<Integer> allVisible = new ArrayList<>(scope.memberIds.size());
		for (Integer id : scope.memberIds) {
			if (lowerQuery.isEmpty() || matchesNodeQuery(graph.activeById.get(id), lowerQuery)) {
				allVisible.add(id);
			}
		}
		Collections.sort(allVisible);
		int total = allVisible.size();

		List<Integer> pageIds = new ArrayList<>(pageSize);
		boolean hasMore = false;
		for (Integer id : allVisible) {
			if (afterId != null && id <= afterId) continue;
			if (pageIds.size() < pageSize) {
				pageIds.add(id);
			} else {
				hasMore = true;
				break;
			}
		}
		Integer nextLastId = hasMore && !pageIds.isEmpty() ? pageIds.get(pageIds.size() - 1) : null;

		Set<Integer> pageIdSet = new LinkedHashSet<>(pageIds);
		Set<Integer> allowedNodes = new HashSet<>(scope.memberIds);
		allowedNodes.addAll(scope.contextualAncestorIds);

		LinkedHashSet<Integer> requiredAncestors = new LinkedHashSet<>();
		for (Integer itemId : pageIds) {
			Set<Integer> visited = new HashSet<>();
			visited.add(itemId);
			Integer currentParent = scope.parentById.get(itemId);
			while (currentParent != null && allowedNodes.contains(currentParent) && visited.add(currentParent)) {
				if (!pageIdSet.contains(currentParent) && requiredAncestors.size() < maxAncestors) {
					requiredAncestors.add(currentParent);
				}
				currentParent = scope.parentById.get(currentParent);
			}
		}

		Set<Integer> includedOnPage = new HashSet<>(pageIdSet);
		includedOnPage.addAll(requiredAncestors);

		List<Integer> sortedAncestors = new ArrayList<>(requiredAncestors);
		Collections.sort(sortedAncestors);

		List<Map<String, Object>> ancestorNodes = new ArrayList<>(sortedAncestors.size());
		for (Integer id : sortedAncestors) {
			loginmaster emp = graph.activeById.get(id);
			if (emp == null) continue;
			ancestorNodes.add(toNodeMap(emp, visibleParentId(id, scope.parentById, includedOnPage)));
		}

		List<Map<String, Object>> itemNodes = new ArrayList<>(pageIds.size());
		for (Integer id : pageIds) {
			loginmaster emp = graph.activeById.get(id);
			if (emp == null) continue;
			itemNodes.add(toNodeMap(emp, visibleParentId(id, scope.parentById, includedOnPage)));
		}

		return new HierarchyPage(scope.scope, total, ancestorNodes, itemNodes, nextLastId);
	}

	private static Integer visibleParentId(
			int nodeId,
			Map<Integer, Integer> parentById,
			Set<Integer> includedOnPage) {
		Integer parentId = parentById.get(nodeId);
		if (parentId == null || parentId == nodeId || !includedOnPage.contains(parentId)) {
			return null;
		}
		return parentId;
	}

	private static Map<String, Object> toNodeMap(loginmaster emp, Integer parentId) {
		Map<String, Object> node = new LinkedHashMap<>();
		node.put("id", emp.getLOGINID());
		node.put("parentId", parentId);
		node.put("name", nonEmptyOrDefault(emp.getFULL_NAME(), trim(emp.getUSERNAME())));
		node.put("role", nonEmptyOrDefault(emp.getDESIGNATION(), nonEmptyOrDefault(emp.getROLE_TYPE(), "Employee")));
		node.put("department", nonEmptyOrDefault(emp.getDEPARTMENT(), "NA"));
		return node;
	}

	private static Map<Integer, Integer> buildProjectParentMap(
			Integer pmId,
			Integer leadId,
			Set<Integer> activeAssignees,
			DirectoryGraph graph) {
		Map<Integer, Integer> parentMap = new HashMap<>(graph.managerById);
		if (pmId != null) {
			parentMap.put(pmId, null);
		}
		if (leadId != null && pmId != null && !leadId.equals(pmId)) {
			parentMap.put(leadId, pmId);
		}
		if (leadId != null) {
			for (Integer assigneeId : activeAssignees) {
				if (assigneeId.equals(leadId) || (pmId != null && assigneeId.equals(pmId))) continue;
				Integer reportingParent = graph.managerById.get(assigneeId);
				if (reportingParent == null || (!reportingParent.equals(leadId)
						&& !graph.isInSubtree(leadId, reportingParent))) {
					parentMap.put(assigneeId, leadId);
				}
			}
		} else if (pmId != null) {
			for (Integer assigneeId : activeAssignees) {
				if (assigneeId.equals(pmId)) continue;
				Integer reportingParent = graph.managerById.get(assigneeId);
				if (reportingParent == null || !graph.isInSubtree(pmId, reportingParent)) {
					parentMap.put(assigneeId, pmId);
				}
			}
		}
		return parentMap;
	}

	private static boolean sameTeamInProject(
			int candidateId,
			int actorId,
			MobileProjectApiState project,
			DirectoryGraph graph) {
		Integer leadId = project.getTeamLeadLoginId();
		if (leadId != null && graph.isInSubtree(leadId, actorId) && graph.isInSubtree(leadId, candidateId)) {
			return true;
		}
		Integer actorMgr = graph.managerById.get(actorId);
		Integer candidateMgr = graph.managerById.get(candidateId);
		return actorMgr != null && actorMgr.equals(candidateMgr);
	}

	private static boolean matchesNodeQuery(loginmaster emp, String lowerQuery) {
		if (emp == null) {
			return false;
		}
		return trim(emp.getFULL_NAME()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trim(emp.getUSERNAME()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trim(emp.getDESIGNATION()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trim(emp.getROLE_TYPE()).toLowerCase(Locale.ROOT).contains(lowerQuery)
				|| trim(emp.getDEPARTMENT()).toLowerCase(Locale.ROOT).contains(lowerQuery);
	}

	private static String trim(String value) {
		return value == null ? "" : value.trim();
	}

	private static String nonEmptyOrDefault(String value, String fallback) {
		String trimmed = trim(value);
		return trimmed.isEmpty() || "NA".equalsIgnoreCase(trimmed) ? fallback : trimmed;
	}

	public static final class DirectoryGraph {
		final String company;
		final TreeMap<Integer, loginmaster> activeById;
		final Map<Integer, Integer> managerById;
		final Map<Integer, List<Integer>> directReportsById;

		DirectoryGraph(
				String company,
				TreeMap<Integer, loginmaster> activeById,
				Map<Integer, Integer> managerById,
				Map<Integer, List<Integer>> directReportsById) {
			this.company = company;
			this.activeById = activeById;
			this.managerById = managerById;
			this.directReportsById = directReportsById;
		}

		public Set<Integer> collectSubtree(int rootLoginId) {
			Set<Integer> result = new TreeSet<>();
			Deque<Integer> queue = new ArrayDeque<>();
			Set<Integer> visited = new HashSet<>();
			visited.add(rootLoginId);
			queue.add(rootLoginId);
			while (!queue.isEmpty()) {
				int current = queue.poll();
				for (Integer child : directReportsById.getOrDefault(current, Collections.emptyList())) {
					if (visited.add(child)) {
						result.add(child);
						queue.add(child);
					}
				}
			}
			return result;
		}

		public boolean isInSubtree(int rootLoginId, int targetLoginId) {
			if (rootLoginId == targetLoginId) {
				return false;
			}
			Set<Integer> visited = new HashSet<>();
			Integer current = managerById.get(targetLoginId);
			while (current != null && visited.add(current)) {
				if (current == rootLoginId) {
					return true;
				}
				current = managerById.get(current);
			}
			return false;
		}
	}

	public static final class ScopeResult {
		final String scope;
		final TreeSet<Integer> memberIds;
		final Set<Integer> contextualAncestorIds;
		final Map<Integer, Integer> parentById;
		final Set<Integer> visibleTaskAssigneeIds;

		ScopeResult(
				String scope,
				TreeSet<Integer> memberIds,
				Set<Integer> contextualAncestorIds,
				Map<Integer, Integer> parentById,
				Set<Integer> visibleTaskAssigneeIds) {
			this.scope = scope;
			this.memberIds = memberIds;
			this.contextualAncestorIds = contextualAncestorIds;
			this.parentById = parentById;
			this.visibleTaskAssigneeIds = visibleTaskAssigneeIds;
		}

		static ScopeResult empty(String scope) {
			return new ScopeResult(scope, new TreeSet<>(), Collections.emptySet(),
					Collections.emptyMap(), Collections.emptySet());
		}
	}

	public static final class HierarchyPage {
		final String scope;
		final int total;
		final List<Map<String, Object>> ancestors;
		final List<Map<String, Object>> items;
		final Integer nextLastId;

		HierarchyPage(
				String scope,
				int total,
				List<Map<String, Object>> ancestors,
				List<Map<String, Object>> items,
				Integer nextLastId) {
			this.scope = scope;
			this.total = total;
			this.ancestors = ancestors;
			this.items = items;
			this.nextLastId = nextLastId;
		}
	}
}
