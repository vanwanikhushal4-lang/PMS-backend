package com.velox.itsm.api;

public class MobileKickoffRequest {

	private String projectHead;
	private String salesManager;
	private String productionManager;
	private String date;
	private String typesMeeting;
	private String typesOfRooms;
	private String roomCapacity;
	private String personInMeeting;
	private String poNumber;
	private String udNumber;
	private String generatedLink;

	public String getProjectHead() { return projectHead; }
	public void setProjectHead(String projectHead) { this.projectHead = projectHead; }
	public String getSalesManager() { return salesManager; }
	public void setSalesManager(String salesManager) { this.salesManager = salesManager; }
	public String getProductionManager() { return productionManager; }
	public void setProductionManager(String productionManager) { this.productionManager = productionManager; }
	public String getDate() { return date; }
	public void setDate(String date) { this.date = date; }
	public String getTypesMeeting() { return typesMeeting; }
	public void setTypesMeeting(String typesMeeting) { this.typesMeeting = typesMeeting; }
	public String getTypesOfRooms() { return typesOfRooms; }
	public void setTypesOfRooms(String typesOfRooms) { this.typesOfRooms = typesOfRooms; }
	public String getRoomCapacity() { return roomCapacity; }
	public void setRoomCapacity(String roomCapacity) { this.roomCapacity = roomCapacity; }
	public String getPersonInMeeting() { return personInMeeting; }
	public void setPersonInMeeting(String personInMeeting) { this.personInMeeting = personInMeeting; }
	public String getPoNumber() { return poNumber; }
	public void setPoNumber(String poNumber) { this.poNumber = poNumber; }
	public String getUdNumber() { return udNumber; }
	public void setUdNumber(String udNumber) { this.udNumber = udNumber; }
	public String getGeneratedLink() { return generatedLink; }
	public void setGeneratedLink(String generatedLink) { this.generatedLink = generatedLink; }
}
