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

import { createRouter, createWebHashHistory } from 'vue-router'
import { Plugin } from '@/types'
import DeviceConfigBackup from '@/containers/DeviceConfigBackup.vue'
import Home from '@/containers/Home.vue'
import FileEditor from '@/containers/FileEditor.vue'
import Graphs from '@/components/Resources/Graphs.vue'
import Resources from '@/components/Resources/Resources.vue'
import ZenithConnect from '@/containers/ZenithConnect.vue'
import ZenithConnectView from '@/components/ZenithConnect/ZenithConnectView.vue'
import ZenithConnectRegister from '@/components/ZenithConnect/ZenithConnectRegister.vue'
import ZenithConnectRegisterResult from '@/components/ZenithConnect/ZenithConnectRegisterResult.vue'
import useSpinner from '@/composables/useSpinner'
import { useMenuStore } from '@/stores/menuStore'
import { ActiveTabs, SnmpLookupEditMode, useSnmpConfigStore } from '@/stores/snmpConfigStore'
import { requireCondition, requireRole } from './guards'
import useRole from '@/composables/useRole'
import {
  IP_INTERFACE_LOOKUP_PATH,
  IP_INTERFACE_LOOKUP_ROUTE_NAME,
  IP_INTERFACE_PATH,
  IP_INTERFACE_ROUTE_NAME
} from '@/lib/ipInterfaceRoute'

// any logged-in user may change graph collections except a read-only one, as on the legacy pages
const READONLY_GRAPH_COLLECTIONS = 'Read-only users cannot change graph collections.'

const { startSpinner, stopSpinner } = useSpinner()

// for backward compatibility with legacy OpenNMS plugins
// should eventually be removed when plugins are compliant with new schema
const isLegacyPlugin = (plugin: Plugin) => {
  if (
    plugin.extensionClass &&
    (plugin.extensionClass === 'org.opennms.plugins.cloud.ui.CloudUiExtension' ||
      plugin.menuEntry === 'Cloud Services') &&
    plugin.moduleFileName === 'uiextension.es.js'
  ) {
    return true
  }

  if (
    plugin.extensionClass &&
    (plugin.extensionClass === 'org.opennms.alec.ui.UIExtension' || plugin.menuEntry === 'ALEC') &&
    plugin.moduleFileName === 'uiextension.es.js'
  ) {
    return true
  }

  return false
}

// getters, so the guard reads the menu store that is active when the navigation runs
const mainMenuLoaded = () => useMenuStore().mainMenuLoaded
const zenithConnectEnabled = () => useMenuStore().mainMenu?.zenithConnectEnabled ?? false

const snmpRoleMsg = 'Must have the proper SNMP role(s) to access SNMP Config.'
const thresholdRoleMsg = 'Must have the admin role to access Threshold Configuration.'
const xmlCollectionRoleMsg = 'Must have the admin role to access the XML Data Collection Configuration.'

// SNMP Config auto-lookup mode. This sets the store to ensure the lookup tab is active and in lookup mode.
// Then SnmpConfigLookupTab will get the 'ipAddress' and 'location' query params and perform the lookup.
const enterSnmpLookupMode = () => {
  const store = useSnmpConfigStore()
  store.setActiveTab(ActiveTabs.Lookup)
  store.setSnmpLookupEditMode(SnmpLookupEditMode.Lookup)
}

const router = createRouter({
  history: createWebHashHistory('/opennms/ui'),
  routes: [
    {
      path: '/',
      name: 'home',
      meta: { title: 'Home' },
      component: Home
    },
    {
      // configurable system-wide dashboard (NMS-19851); home route repoints here at cutover
      path: '/dashboard',
      name: 'Dashboard',
      meta: { title: 'Dashboard' },
      component: () => import('@/containers/Dashboard.vue')
    },
    {
      // for compatibility with legacy plugins
      // should be removed when all plugins have unique 'extensionId' and follow new pattern
      path: '/plugins/:extensionId/:resourceRootPath/:moduleFileName',
      name: 'Plugin',
      meta: { title: 'Plugin' },
      props: true,
      component: () => import('@/containers/Plugin.vue')
    },
    {
      path: '/file-editor',
      name: 'FileEditor',
      meta: { title: 'File Editor' },
      component: FileEditor,
      beforeEnter: requireRole('filesystemEditorRole', 'No role access to file editor.')
    },
    {
      path: '/distributed-monitoring',
      name: 'Manage Minions and Locations',
      meta: { title: 'Manage Minions and Locations' },
      component: () => import('@/containers/DistributedMonitoring.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage distributed monitoring.')
    },
    {
      path: '/admin/applications',
      name: 'Manage Applications',
      meta: { title: 'Manage Applications' },
      component: () => import('@/containers/ManageApplications.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage applications.')
    },
    // redirects from the old page routes
    {
      path: '/admin/minions',
      redirect: { path: '/distributed-monitoring', query: { tab: 'minions' }}
    },
    {
      path: '/admin/monitoring-locations',
      redirect: { path: '/distributed-monitoring', query: { tab: 'locations' }}
    },
    {
      path: '/admin/surveillance-categories',
      name: 'Surveillance Categories',
      meta: { title: 'Surveillance Categories' },
      component: () => import('@/containers/ManageCategories.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage surveillance categories.')
    },
    {
      path: '/configuration',
      name: 'Configuration',
      meta: { title: 'External Requisitions and Thread Pools' },
      component: () => import('@/containers/ProvisionDConfig.vue'),
      beforeEnter: requireRole('adminRole', 'No role access to external requisitions.')
    },
    {
      path: '/logs',
      name: 'Logs',
      meta: { title: 'Logs' },
      component: () => import('@/containers/Logs.vue'),
      beforeEnter: requireRole('adminRole', 'No role access to logs.')
    },
    {
      path: '/admin/users',
      name: 'Manage Users',
      meta: { title: 'Manage Users' },
      component: () => import('@/containers/ManageUsers.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage users.')
    },
    {
      path: '/notifications',
      name: 'Notifications',
      meta: { title: 'Notifications' },
      component: () => import('@/containers/Notifications.vue')
    },
    {
      path: '/notifications-config',
      name: 'Notifications Configuration',
      meta: { title: 'Configure Notifications' },
      component: () => import('@/containers/NotificationsConfig.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to configure notifications.')
    },
    {
      path: '/admin/groups',
      name: 'Manage Groups',
      meta: { title: 'Manage Groups' },
      component: () => import('@/containers/ManageGroups.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage groups.')
    },
    {
      path: '/admin/oncall-roles',
      name: 'Manage On-Call Roles',
      meta: { title: 'Manage On-Call Roles' },
      component: () => import('@/containers/ManageOnCallRoles.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage on-call roles.')
    },
    {
      path: '/admin/wsman-config',
      name: 'Manage WS-Man',
      meta: { title: 'Manage WS-Man' },
      component: () => import('@/containers/ManageWsman.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage WS-Man configuration.')
    },
    {
      path: '/scheduled-outages',
      name: 'Scheduled Outages',
      meta: { title: 'Scheduled Outages' },
      component: () => import('@/containers/ScheduledOutages.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage scheduled outages.')
    },
    {
      path: '/scheduled-outages/edit',
      name: 'Edit Scheduled Outage',
      meta: { title: 'Scheduled Outage' },
      component: () => import('@/containers/ScheduledOutageEditor.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to manage scheduled outages.')
    },
    {
      path: '/map',
      name: 'Map',
      meta: { title: 'Map' },
      component: () => import('@/containers/Map.vue'),
      children: [
        {
          path: '',
          name: 'MapAlarms',
          component: () => import('@/components/Map/MapAlarmsGrid.vue')
        },
        {
          path: 'nodes',
          name: 'MapNodes',
          component: () => import('@/components/Map/MapNodesGrid.vue')
        }
      ]
    },
    {
      // Topology type lives in the path (custom today; enlinkd-l2/bsm/... later);
      // the specific view is a `?view=<name>` query so it's bookmarkable.
      // Bare /topology redirects to the custom catalog.
      path: '/topology',
      redirect: '/topology/custom'
    },
    {
      path: '/topology/:source',
      name: 'Topology',
      meta: { title: 'Topology' },
      component: () => import('@/containers/Topology.vue')
    },
    {
      path: '/nodes',
      name: 'Nodes',
      meta: { title: 'Nodes' },
      component: () => import('@/containers/Nodes.vue')
    },
    {
      path: '/inventory-search',
      name: 'Search Inventory',
      meta: { title: 'Search Inventory' },
      component: () => import('@/containers/InventorySearch.vue')
    },
    {
      // :id is a node id or foreignSource:foreignId, as the legacy element/node.jsp?node= took.
      // NodeDetails parses it: a foreign id is resolved and replaced with the node id, and an
      // invalid or unknown one shows its own message instead of falling through to the catch-all.
      path: '/node/:id',
      name: 'Node Details',
      meta: { title: 'Node Details' },
      props: true,
      component: () => import('@/containers/NodeDetails.vue')
    },
    {
      // The same id as Node Details: a foreign id is resolved and replaced with the node id here.
      path: '/node/:id/availability',
      name: 'Node Availability',
      meta: { title: 'Node Availability' },
      props: true,
      component: () => import('@/containers/NodeAvailability.vue')
    },
    {
      // The same id as Node Details, and the address as stored (vue-router encodes it in the path).
      path: IP_INTERFACE_PATH,
      name: IP_INTERFACE_ROUTE_NAME,
      meta: { title: 'IP Interface' },
      props: true,
      component: () => import('@/containers/IpInterfaceDetails.vue')
    },
    {
      // An interface by its database id, replaced with the route above once it is found.
      path: IP_INTERFACE_LOOKUP_PATH,
      name: IP_INTERFACE_LOOKUP_ROUTE_NAME,
      meta: { title: 'IP Interface' },
      props: true,
      component: () => import('@/containers/IpInterfaceLookup.vue')
    },
    {
      path: '/adhoc-graphs',
      name: 'AdhocGraphs',
      meta: { title: 'Custom Performance Graphs' },
      component: () => import('@/containers/AdhocGraphs.vue')
    },
    {
      // Graph-only view of an ad-hoc graph, rendered entirely from the query
      // string. This is what the builder's pop-out button opens in a new tab.
      path: '/adhoc-graphs/view',
      name: 'AdhocGraphsView',
      meta: { title: 'Custom Performance Graph' },
      component: () => import('@/containers/AdhocGraphs.vue'),
      props: { viewOnly: true }
    },
    {
      path: '/resource-graphs',
      name: 'ResourceGraphs',
      meta: { title: 'Resource Graphs' },
      component: () => import('@/containers/ResourceGraphs.vue'),
      children: [
        {
          path: '',
          name: 'Resources',
          component: Resources
        },
        {
          path: 'graphs/:label/:singleGraphDefinition/:singleGraphResourceId',
          component: Graphs,
          props: true
        },
        {
          path: 'forecast/:label/:forecastDefinition/:forecastResourceId',
          name: 'Forecast',
          meta: { title: 'Forecast Graph' },
          component: () => import('@/components/Resources/ForecastGraph.vue'),
          props: true
        },
        {
          path: 'graphs',
          name: 'Graphs',
          component: Graphs
        }
      ]
    },
    {
      path: '/graph-collections',
      name: 'GraphCollections',
      meta: { title: 'Graph Collections' },
      component: () => import('@/containers/GraphCollections.vue')
    },
    {
      path: '/graph-collections/new',
      name: 'GraphCollectionNew',
      meta: { title: 'New Graph Collection' },
      component: () => import('@/containers/GraphCollectionEditor.vue'),
      beforeEnter: requireCondition(() => useRole().rolesAreLoaded.value, () => !useRole().readOnlyRole.value, READONLY_GRAPH_COLLECTIONS)
    },
    {
      path: '/graph-collections/:id(\\d+)/edit',
      name: 'GraphCollectionEdit',
      meta: { title: 'Edit Graph Collection' },
      component: () => import('@/containers/GraphCollectionEditor.vue'),
      props: true,
      beforeEnter: requireCondition(() => useRole().rolesAreLoaded.value, () => !useRole().readOnlyRole.value, READONLY_GRAPH_COLLECTIONS)
    },
    {
      // A collection built on the fly for a node (by id, by foreignSource:foreignId, or by domain),
      // one graph per SNMP interface; nothing is stored. The static segment outranks :id below.
      path: '/graph-collections/node/:nodeId([1-9]\\d*)',
      name: 'GraphCollectionNode',
      meta: { title: 'Graph Collection' },
      component: () => import('@/containers/GraphCollectionView.vue'),
      props: route => ({ kind: 'node', source: route.params.nodeId })
    },
    {
      path: '/graph-collections/nodeSource/:nodeSource',
      name: 'GraphCollectionNodeSource',
      meta: { title: 'Graph Collection' },
      component: () => import('@/containers/GraphCollectionView.vue'),
      props: route => ({ kind: 'nodeSource', source: route.params.nodeSource })
    },
    {
      path: '/graph-collections/domain/:domain',
      name: 'GraphCollectionDomain',
      meta: { title: 'Graph Collection' },
      component: () => import('@/containers/GraphCollectionView.vue'),
      props: route => ({ kind: 'domain', source: route.params.domain })
    },
    {
      // ids start at 0 in ksc-performance-reports.xml, so 0 is a real collection here
      path: '/graph-collections/:id(\\d+)',
      name: 'GraphCollectionView',
      meta: { title: 'Graph Collection' },
      component: () => import('@/containers/GraphCollectionView.vue'),
      props: true
    },
    {
      path: '/open-api',
      name: 'OpenAPI',
      meta: { title: 'OpenAPI Documentation' },
      component: () => import('@/containers/OpenAPI.vue')
    },
    {
      path: '/device-config-backup',
      name: 'DeviceConfigBackup',
      meta: { title: 'Device Config Backup' },
      component: DeviceConfigBackup,
      beforeEnter: requireRole('dcbRole', 'No role access to DCB.')
    },
    {
      path: '/scv',
      name: 'SCV',
      meta: { title: 'Secure Credentials Vault' },
      component: () => import('@/containers/SecureCredentialsVault.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to access SCV.')
    },
    {
      path: '/system-report',
      name: 'Generate System Report',
      meta: { title: 'Generate System Report' },
      component: () => import('@/containers/SystemReport.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to generate a system report.')
    },
    {
      path: '/about',
      name: 'About',
      meta: { title: 'About' },
      component: () => import('@/containers/About.vue')
    },
    {
      path: '/documentation',
      name: 'Documentation',
      meta: { title: 'Documentation' },
      component: () => import('@/containers/Documentation.vue')
    },
    {
      path: '/commercial-support',
      name: 'Commercial Support',
      meta: { title: 'Commercial Support' },
      component: () => import('@/containers/CommercialSupport.vue')
    },
    {
      path: '/community-resources',
      name: 'Community Resources',
      meta: { title: 'Community Resources' },
      component: () => import('@/containers/CommunityResources.vue')
    },
    {
      path: '/snmp-config',
      name: 'SNMP Config',
      meta: { title: 'Manage SNMP Configuration' },
      component: () => import('@/containers/SnmpConfiguration.vue'),
      beforeEnter: requireRole('snmpRole', snmpRoleMsg)
    },
    {
      path: '/snmp-config/lookup',
      name: 'SNMP Config Lookup',
      meta: { title: 'Manage SNMP Configuration' },
      component: () => import('@/containers/SnmpConfiguration.vue'),
      beforeEnter: [requireRole('snmpRole', snmpRoleMsg), enterSnmpLookupMode]
    },
    {
      path: '/usage-statistics',
      name: 'Usage Statistics',
      meta: { title: 'Usage Statistics Collection' },
      component: () => import('@/containers/UsageStatistics.vue'),
      beforeEnter: requireRole('adminRole', 'Must be admin to access Usage Statistics.')
    },
    {
      path: '/zenith-connect',
      name: 'ZenithConnect',
      meta: { title: 'Zenith Connect' },
      component: ZenithConnect,
      beforeEnter: requireCondition(mainMenuLoaded, zenithConnectEnabled, 'Zenith Connect must be enabled.'),
      children: [
        {
          path: '',
          name: 'View',
          component: ZenithConnectView
        },
        {
          path: 'register',
          name: 'Register',
          meta: { title: 'Zenith Connect Registration' },
          component: ZenithConnectRegister
        },
        {
          path: 'register-result',
          name: 'Register Result',
          meta: { title: 'Zenith Connect Registration Result' },
          component: ZenithConnectRegisterResult
        }
      ]
    },
    {
      path: '/event-config',
      name: 'Event Configuration',
      meta: { title: 'Manage Event Configurations' },
      component: () => import('@/containers/EventConfiguration.vue')
    },
    {
      path: '/event-config/:id',
      name: 'Event Configuration Detail',
      meta: { title: 'Event Configuration Source' },
      component: () => import('@/containers/EventConfigurationDetail.vue')
    },
    {
      path: '/event-config/create',
      name: 'Event Configuration Create',
      // creates or edits an event; the page puts Create or Edit in the title
      meta: { title: 'Event Configuration' },
      component: () => import('@/containers/EventConfigEventCreate.vue')
    },
    {
      path: '/snmp-data-collection',
      name: 'SNMP Data Collection',
      meta: { title: 'SNMP Data Collection' },
      component: () => import('@/containers/SnmpDataCollection.vue')
    },
    {
      // :id can be either a source id for an existing source, or 'create' for creating a new source
      path: '/snmp-data-collection/source/:id',
      name: 'SNMP Data Collection Source Detail',
      meta: { title: 'SNMP Data Collection Source' },
      component: () => import('@/containers/SnmpDataCollectionSourceDetail.vue')
    },
    {
      path: '/snmp-data-collection/profile/:id',
      name: 'SNMP Data Collection Profile Detail',
      meta: { title: 'SNMP Data Collection Profile' },
      component: () => import('@/components/SnmpDataCollection/SnmpDataCollectionProfile/SnmpDataCollectionProfileDetails.vue')
    },
    {
      path: '/trapd-config',
      name: 'Trapd Configuration',
      meta: { title: 'Trap Configuration' },
      component: () => import('@/containers/TrapdConfiguration.vue')
    },
    {
      path: '/threshold-config',
      name: 'Threshold Configuration',
      meta: { title: 'Threshold Configuration' },
      component: () => import('@/containers/ThresholdConfiguration.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      // Successor of the legacy '?groupName=X&editGroup' deep link, so runbooks can keep linking a group.
      path: '/threshold-config/group/:name',
      name: 'Threshold Group Detail',
      meta: { title: 'Threshold Group' },
      component: () => import('@/containers/ThresholdGroupDetail.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/package/:name',
      name: 'Threshold Package Detail',
      meta: { title: 'Threshold Package' },
      component: () => import('@/containers/ThresholdPackageDetail.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      // Not '/threshold-config/group/create', so a group named 'create' stays reachable.
      path: '/threshold-config/create-group',
      name: 'Threshold Group Create',
      meta: { title: 'Create Threshold Group' },
      component: () => import('@/containers/ThresholdGroupEdit.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/group/:name/edit',
      name: 'Threshold Group Edit',
      meta: { title: 'Edit Threshold Group' },
      component: () => import('@/containers/ThresholdGroupEdit.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/group/:name/:kind(threshold|expression)/create',
      name: 'Threshold Definition Create',
      meta: { title: 'Create Threshold Definition' },
      component: () => import('@/containers/ThresholdDefinitionEdit.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/group/:name/:kind(threshold|expression)/:index(\\d+)/edit',
      name: 'Threshold Definition Edit',
      meta: { title: 'Edit Threshold Definition' },
      component: () => import('@/containers/ThresholdDefinitionEdit.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/create-package',
      name: 'Threshold Package Create',
      meta: { title: 'Create Threshold Package' },
      component: () => import('@/containers/ThresholdPackageCreate.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/package/:name/service/create',
      name: 'Threshold Service Create',
      meta: { title: 'Create Threshold Service' },
      component: () => import('@/containers/ThresholdServiceEdit.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    {
      path: '/threshold-config/package/:name/service/:index(\\d+)/edit',
      name: 'Threshold Service Edit',
      meta: { title: 'Edit Threshold Service' },
      component: () => import('@/containers/ThresholdServiceEdit.vue'),
      beforeEnter: requireRole('adminRole', thresholdRoleMsg)
    },
    // XML collector configuration
    {
      path: '/xml-collection-config',
      name: 'XML Collection Configuration',
      meta: { title: 'XML Data Collection Configuration' },
      component: () => import('@/containers/XmlCollectionConfiguration.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      // Not '/xml-collection-config/collection/create', so a collection named 'create' stays reachable.
      path: '/xml-collection-config/create-collection',
      name: 'XML Collection Create',
      meta: { title: 'Create XML Collection' },
      component: () => import('@/containers/XmlCollectionEdit.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/xml-collection-config/collection/:name',
      name: 'XML Collection Detail',
      meta: { title: 'XML Collection' },
      component: () => import('@/containers/XmlCollectionDetail.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/xml-collection-config/collection/:name/edit',
      name: 'XML Collection Edit',
      meta: { title: 'Edit XML Collection' },
      component: () => import('@/containers/XmlCollectionEdit.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/xml-collection-config/collection/:name/source/create',
      name: 'XML Source Create',
      meta: { title: 'Create XML Source' },
      component: () => import('@/containers/XmlSourceEdit.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/xml-collection-config/collection/:name/source/:index(\\d+)/edit',
      name: 'XML Source Edit',
      meta: { title: 'Edit XML Source' },
      component: () => import('@/containers/XmlSourceEdit.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/xml-collection-config/create-group-file',
      name: 'XML Group File Create',
      meta: { title: 'Create XML Group File' },
      component: () => import('@/containers/XmlGroupFileEdit.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/xml-collection-config/group-file/:id',
      name: 'XML Group File',
      meta: { title: 'XML Group File' },
      component: () => import('@/containers/XmlGroupFileEdit.vue'),
      beforeEnter: requireRole('adminRole', xmlCollectionRoleMsg)
    },
    {
      path: '/mib-compiler',
      name: 'MIB Compiler',
      meta: { title: 'MIB Compiler' },
      component: () => import('@/containers/MibCompiler.vue'),
      beforeEnter: requireRole('adminRole', 'No role access to the MIB compiler.')
    },
    {
      path: '/mib-compiler/edit',
      name: 'Edit MIB File',
      meta: { title: 'Edit MIB File' },
      component: () => import('@/containers/EditMibFile.vue'),
      beforeEnter: requireRole('adminRole', 'No role access to the MIB compiler.')
    },
    {
      path: '/:pathMatch(.*)*', // catch other paths and redirect
      redirect: '/'
    }
  ]
})

router.beforeEach(() => startSpinner())
router.afterEach(() => stopSpinner())
export default router
export { isLegacyPlugin }
