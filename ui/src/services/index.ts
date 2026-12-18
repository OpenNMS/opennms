///
/// Licensed to The OpenNMS Group, Inc (TOG) under one or more
/// contributor license agreements.  See the LICENSE.md file
/// distributed with this work for additional information
/// regarding copyright ownership.
///
/// TOG licenses this file to You under the GNU Affero General
/// Public License Version 3 (the "License") or (at your option)
/// any later version.  You may not use this file except in
/// compliance with the License.  You may obtain a copy of the
/// License at:
///
///      https://www.gnu.org/licenses/agpl-3.0.txt
///
/// Unless required by applicable law or agreed to in writing,
/// software distributed under the License is distributed on an
/// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
/// either express or implied.  See the License for the specific
/// language governing permissions and limitations under the
/// License.
///

import {
  getNodes,
  getNodesByFilterRule,
  getNodeById,
  lookupNodeById,
  resolveNodeId,
  getNodeAlarmStatus,
  getNodeNotificationStatus,
  getNodeCriticalPath,
  getNodeIpInterfaces,
  getNodeSnmpInterfaces,
  getNodeAvailabilityPercentage,
  getNodeIdsInCategory,
  getNodeIdsByIpAddress
} from './nodeService'
import { getNodeOutageTimeline } from './nodeAvailabilityTimelineService'
import { getNodeOutages, getOutages } from './outageService'
import { nodeExistsInRequisition } from './requisitionService'
import { getNodeEnlinkdElements } from './enlinkdService'
import { getCategories } from './categoryService'
import {
  addNodeToCategory,
  createCategory,
  deleteCategory,
  listCategories,
  removeNodeFromCategory,
  updateCategoryDescription
} from './categoryAdminService'
import { getMonitoringLocations } from './monitoringLocationService'
import {
  createMonitoringLocation,
  deleteMonitoringLocation,
  getApplicationsUsingPerspective,
  getNodeCountByLocation,
  getPerspectiveOutageCount,
  listMonitoringLocations,
  updateMonitoringLocation
} from './monitoringLocationAdminService'
import {
  createApplication,
  deleteApplication,
  getApplicationMembers,
  listApplicationSummaries,
  searchServiceCandidates,
  updateApplicationMembers
} from './applicationAdminService'
import { getServiceTypes } from './serviceTypes'
import { getProvisionDService, putProvisionDService } from './configurationService'
import {
  getGraphNodesNodes,
  getGraphDefinitionsByResourceId,
  getDefinitionData,
  getGraphMetrics,
  getGraphResourcesForNode
} from './graphService'

import {
  getDeviceConfigBackups,
  backupDeviceConfig,
  downloadDeviceConfigs,
  getVendorOptions,
  getOsImageOptions,
  getHistoryByIpInterface
} from './deviceService'

import { getGeolocationConfig } from './geolocationService'
import { getMainMenu, getNotificationSummary } from './menuService'
import { getMainMonitoringSystem } from './monitoringSystemService'
import { getFileNames, getFile, getSnippets, postFile, deleteFile, getFileExtensions } from './configService'
import { getAliases, getAllCredentials, getCredentialsByAlias, addCredentials, updateCredentials } from './scvService'

import { getAlarms, modifyAlarm } from './alarmService'
import { getEvents } from './eventService'
import { getNodeIfServices, getNodeServicesByName } from './ifService'
import {
  deleteIpInterface,
  getIpInterfaceById,
  getIpInterfacePollingPackages,
  getIpInterfaceServices,
  getNodeIpInterface,
  getNodeIpInterfaceCount
} from './ipInterfaceDetailsService'
import { getIpInterfaces, getNodeIpInterfaceQuery } from './ipInterfaceService'
import { getSnmpInterfaces, getNodeSnmpInterfaceQuery } from './snmpInterfaceService'
import { getFlowGraphUrl } from './flowService'
import { search } from './searchService'
import { performLogout } from './logoutService'
import { getLogs, getLog } from './logsService'
import { getWhoAmI } from './whoAmIService'
import { getInfo } from './infoService'
import { getOpenApiV1, getOpenApi } from './helpService'
import { getResources, getResourceForNode, getResourceById } from './resourceService'
import { getPlugins } from './pluginService'
import {
  getUsageStatistics,
  getUsageStatisticsMetadata,
  getUsageStatisticsStatus,
  setUsageStatisticsStatus
} from './usageStatisticsService'
import { addZenithRegistration, getZenithRegistrations } from './zenithConnectService'
import {
  createThresholdGroup,
  createThreshdPackage,
  deleteThresholdGroup,
  deleteThreshdPackage,
  downloadThresholdingConfiguration,
  downloadThreshdConfiguration,
  getThresholdGroup,
  getThresholdGroups,
  getThresholdingMetadata,
  getThreshdConfiguration,
  getThreshdPackage,
  getThreshdPackages,
  updateThresholdGroup,
  updateThreshdConfiguration,
  updateThreshdPackage,
  uploadThresholdingConfiguration,
  uploadThreshdConfiguration
} from './thresholdConfigurationService'
import {
  createXmlCollection,
  createXmlGroupFile,
  deleteXmlCollection,
  deleteXmlGroupFile,
  downloadXmlCollectionConfiguration,
  getXmlCollection,
  getXmlCollectionMetadata,
  getXmlCollections,
  getXmlGroupFile,
  getXmlGroupFiles,
  updateXmlCollection,
  updateXmlGroupFile,
  uploadXmlCollectionConfiguration,
  uploadXmlCollectionXml
} from './xmlCollectionConfigService'
import { deleteMinion, getCoreVersion, getMinion, getMinionNodeIds, listMinions } from './minionAdminService'
import { getSystemReportPlugins, getSystemReportFormatters, generateSystemReport } from './systemReportService'
import { getAbout } from './aboutService'
import { getRequisitionNames, getWsmanConfig, getWsmanDataCollection, getWsmanReadiness, getWsmanStatus, resetWsmanDataCollection, runWsmanReadinessAction, syncWsmanDefinition, updateWsmanConfig, updateWsmanDataCollectionFile } from './wsmanAdminService'
import {
  createManagedUser,
  deleteManagedUser,
  getAvailableUserRoles,
  getManagedUserSummaries,
  getManagedUsers,
  renameManagedUser,
  setManagedUserPassword,
  updateManagedUser
} from './userAdminService'
import {
  addDestinationPath,
  addEventNotification,
  applyPathOutage,
  deleteDestinationPath,
  deleteEventNotification,
  deletePathOutage,
  getDestinationPaths,
  getEventNotifications,
  getNotificationCommands,
  getNotificationConfigStatus,
  getNotificationGroups,
  getNotificationServices,
  getNotificationUsers,
  getOnCallRoles,
  getPathOutages,
  previewPathOutageRule,
  searchEventConfUeis,
  setEventNotificationStatus,
  setNotificationConfigStatus,
  testDestinationPath,
  updateDestinationPath,
  updateEventNotification,
  validateNotificationRule
} from './notificationConfigService'
import { acknowledgeNotification, browseNotifications } from './notificationService'
import {
  addGraphToCollection,
  createGraphCollection,
  deleteGraphCollection,
  getGraphCollection,
  getGraphCollectionTimespans,
  getGraphCollections,
  getResolvedGraphCollection,
  getResolvedSyntheticGraphCollection,
  reloadGraphCollections,
  updateGraphCollection
} from './graphCollectionsService'
import {
  createManagedGroup,
  deleteManagedGroup,
  getAvailableGroupCategories,
  getGroupMemberCandidates,
  getManagedGroups,
  renameManagedGroup,
  updateManagedGroup
} from './groupAdminService'
import {
  createManagedOnCallRole,
  deleteManagedOnCallRole,
  getManagedOnCallRoles,
  getOnCallScheduleSettings,
  previewOnCallCalendar,
  renameManagedOnCallRole,
  updateManagedOnCallRole
} from './onCallRoleAdminService'

export default {
  createXmlCollection,
  createXmlGroupFile,
  deleteXmlCollection,
  deleteXmlGroupFile,
  downloadXmlCollectionConfiguration,
  getXmlCollection,
  getXmlCollectionMetadata,
  getXmlCollections,
  getXmlGroupFile,
  getXmlGroupFiles,
  updateXmlCollection,
  updateXmlGroupFile,
  uploadXmlCollectionConfiguration,
  uploadXmlCollectionXml,
  createThresholdGroup,
  createThreshdPackage,
  deleteThresholdGroup,
  deleteThreshdPackage,
  downloadThresholdingConfiguration,
  downloadThreshdConfiguration,
  getThresholdGroup,
  getThresholdGroups,
  getThresholdingMetadata,
  getThreshdConfiguration,
  getThreshdPackage,
  getThreshdPackages,
  updateThresholdGroup,
  updateThreshdConfiguration,
  updateThreshdPackage,
  uploadThresholdingConfiguration,
  uploadThreshdConfiguration,
  getMinionNodeIds,
  getCoreVersion,
  listMinions,
  deleteMinion,
  getMinion,
  search,
  getAbout,
  getSystemReportPlugins,
  getSystemReportFormatters,
  generateSystemReport,
  getInfo,
  getNodes,
  getNodesByFilterRule,
  getNodeIdsInCategory,
  getNodeIdsByIpAddress,
  getAlarms,
  getEvents,
  modifyAlarm,
  getNodeById,
  lookupNodeById,
  resolveNodeId,
  getNodeAlarmStatus,
  getNodeNotificationStatus,
  getNodeCriticalPath,
  getNodeOutages,
  getOutages,
  nodeExistsInRequisition,
  getNodeEnlinkdElements,
  getNodeIfServices,
  getNodeIpInterface,
  getIpInterfaceById,
  getIpInterfaceServices,
  getIpInterfacePollingPackages,
  deleteIpInterface,
  getNodeIpInterfaceCount,
  getNodeServicesByName,
  getIpInterfaces,
  getNodeIpInterfaceQuery,
  getSnmpInterfaces,
  getFlowGraphUrl,
  getNodeSnmpInterfaceQuery,
  getGraphNodesNodes,
  getNodeIpInterfaces,
  getNodeSnmpInterfaces,
  getNodeAvailabilityPercentage,
  getNodeOutageTimeline,
  getCategories,
  addNodeToCategory,
  createCategory,
  deleteCategory,
  listCategories,
  removeNodeFromCategory,
  updateCategoryDescription,
  getMonitoringLocations,
  createMonitoringLocation,
  deleteMonitoringLocation,
  getApplicationsUsingPerspective,
  getNodeCountByLocation,
  getPerspectiveOutageCount,
  listMonitoringLocations,
  listApplicationSummaries,
  createApplication,
  deleteApplication,
  getApplicationMembers,
  updateApplicationMembers,
  searchServiceCandidates,
  updateMonitoringLocation,
  getLog,
  getLogs,
  getFile,
  postFile,
  getWhoAmI,
  deleteFile,
  getSnippets,
  getGeolocationConfig,
  getMainMenu,
  getNotificationSummary,
  getMainMonitoringSystem,
  getFileNames,
  getFileExtensions,
  getOpenApiV1,
  getOpenApi,
  getProvisionDService,
  putProvisionDService,
  getResources,
  getGraphMetrics,
  getGraphResourcesForNode,
  getDefinitionData,
  getResourceForNode,
  getResourceById,
  getGraphDefinitionsByResourceId,
  getPlugins,
  getServiceTypes,
  getDeviceConfigBackups,
  backupDeviceConfig,
  downloadDeviceConfigs,
  getVendorOptions,
  getOsImageOptions,
  getHistoryByIpInterface,
  getAliases,
  getAllCredentials,
  getCredentialsByAlias,
  addCredentials,
  updateCredentials,
  getUsageStatistics,
  getUsageStatisticsMetadata,
  getUsageStatisticsStatus,
  setUsageStatisticsStatus,
  addZenithRegistration,
  getZenithRegistrations,
  performLogout,
  createManagedUser,
  deleteManagedUser,
  getAvailableUserRoles,
  getManagedUserSummaries,
  getManagedUsers,
  renameManagedUser,
  setManagedUserPassword,
  updateManagedUser,
  acknowledgeNotification,
  addDestinationPath,
  addEventNotification,
  applyPathOutage,
  browseNotifications,
  deleteDestinationPath,
  deleteEventNotification,
  deletePathOutage,
  getPathOutages,
  previewPathOutageRule,
  getDestinationPaths,
  getEventNotifications,
  getNotificationCommands,
  getNotificationConfigStatus,
  getNotificationGroups,
  getNotificationServices,
  getNotificationUsers,
  getOnCallRoles,
  searchEventConfUeis,
  setEventNotificationStatus,
  setNotificationConfigStatus,
  testDestinationPath,
  updateDestinationPath,
  updateEventNotification,
  validateNotificationRule,
  createManagedGroup,
  deleteManagedGroup,
  getAvailableGroupCategories,
  getGroupMemberCandidates,
  getManagedGroups,
  renameManagedGroup,
  updateManagedGroup,
  createManagedOnCallRole,
  deleteManagedOnCallRole,
  getManagedOnCallRoles,
  getOnCallScheduleSettings,
  previewOnCallCalendar,
  renameManagedOnCallRole,
  updateManagedOnCallRole,
  getWsmanConfig,
  getWsmanDataCollection,
  getWsmanStatus,
  getRequisitionNames,
  getWsmanReadiness,
  runWsmanReadinessAction,
  resetWsmanDataCollection,
  syncWsmanDefinition,
  updateWsmanConfig,
  updateWsmanDataCollectionFile,
  addGraphToCollection,
  createGraphCollection,
  deleteGraphCollection,
  getGraphCollection,
  getGraphCollectionTimespans,
  getGraphCollections,
  getResolvedGraphCollection,
  getResolvedSyntheticGraphCollection,
  reloadGraphCollections,
  updateGraphCollection
}
