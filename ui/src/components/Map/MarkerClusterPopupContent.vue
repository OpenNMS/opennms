<template>
  <div class="marker-cluster-popup" ref="clusterPopupContent" v-if="cluster">
    <div class="marker-cluster-popup-content">
      <h3>Nodes: {{ cluster.getChildCount() }}</h3>
      <br />
      <div class="marker-cluster-header-info">
        <div class="col">
          <span class="larger-icon"><OnmsIcon :icon="Location" /></span>
          <span>{{ latitude }}, {{ longitude }}</span>
        </div>
        <div class="col">
          <span><a :href="getTopologyLink()">View in Topology Map</a></span>
        </div>
      </div>
      <br />
      <div id="wrap">
        <table>
          <thead>
            <tr>
              <th>Node</th>
              <th>IP Address</th>
              <th>Status</th>
            </tr>
          </thead>
          <tbody>
            <template v-for="info of getItems()" :key="info.name">
              <tr>
                <td><a :href="info.link">{{ info.name }}</a></td>
                <td>
                  <!-- one line per address: joined on one line, several widened the column and pushed Status out of view -->
                  <div v-for="ip in info.ipAddresses" :key="ip" data-test="ip-address">{{ ip }}</div>
                </td>
                <td>
                  <div :class="['alarm-severity', `severity-badge--${severityKey(info.severity ?? 'NORMAL')}`]">
                    <span>{{ info.severity || 'NORMAL' }}</span>
                  </div>
                </td>
              </tr>
            </template>
          </tbody>
        </table>
      </div>
    </div>
  </div>
</template>

<script setup lang ="ts">
import { PropType, computed } from 'vue'
import { compareBy } from '@/lib/sorting'
import { severityKey } from '@/lib/severity'
import { Marker, MarkerCluster as Cluster } from 'leaflet'
import { OnmsIcon } from '@opennms/onms-ui'
import Location from '@opennms/onms-ui/icons/action/Location.vue'
import { useMapStore } from '@/stores/mapStore'
import { useMenuStore } from '@/stores/menuStore'
import { IpInterface, Node } from '@/types'
import { MainMenu } from '@/types/mainMenu'
import { useRouter } from 'vue-router'
import { nodeDetailsRoute } from '@/lib/nodeDetailsRoute'

interface ClusterInfo {
  description: string
  id: string
  ipAddresses: string[]
  link: string
  name: string
  severity: string
}

const props = defineProps({
  cluster: { type: Object as PropType<Cluster>, default: () => {
    return
  } },
  ipListForNode: { type: Function as PropType<(node: Node | null) => IpInterface[]>, required: true }
})

const router = useRouter()
const mapStore = useMapStore()
const menuStore = useMenuStore()

const mainMenu = computed<MainMenu>(() => menuStore.mainMenu)
const nodes = computed<Node[]>(() => mapStore.getNodes())
const nodeLabelAlarmSeverityMap = computed(() => mapStore.getNodeAlarmSeverityMap())
const latitude = computed(() => props.cluster.getLatLng().lat.toFixed(6))
const longitude = computed(() => props.cluster.getLatLng().lng.toFixed(6))

const ipAddressesForNode = (node: Node | null): string[] => {
  // the same address can sit on two interfaces; list it once
  const addresses = [...new Set(props.ipListForNode(node).map(ip => ip?.ipAddress).filter(ip => !!ip))]
  return addresses.length ? addresses : ['N/A']
}

const nodeFromMarker = (marker: Marker<any>) => {
  const name = (marker as any).options.name
  return nodes.value.find(n => n.label === name) || null
}

const getTopologyLink = () => {
  const children = props.cluster.getAllChildMarkers()
  const vertices = children
    .map(m => nodeFromMarker(m)?.id || '')
    .filter(id => id.length > 0)
    .join(',')

  return `${mainMenu.value.baseHref}topology?provider=Enhanced Linkd&focus-vertices=${vertices}`
}

const getItems = () => {
  const children = props.cluster.getAllChildMarkers()
  const currentNodes = children.map(m => nodeFromMarker(m)).filter(n => n !== null)

  const items = currentNodes.map((node) => {
    const nodeId = node?.id || ''
    const nodeLink = (nodeId && router.resolve(nodeDetailsRoute(nodeId)).href) || '#'
    const description = node?.assetRecord?.description || 'N/A'
    const severity = nodeLabelAlarmSeverityMap.value[node?.label || '']
    const ipAddresses = ipAddressesForNode(node)

    return {
      name: node?.label || '',
      description,
      id: nodeId,
      ipAddresses,
      link: nodeLink,
      severity
    } as ClusterInfo
  })

  return items.sort(compareBy<ClusterInfo>('name'))
}
</script>

<style lang="scss" scoped>
@import "@/styles/onms-table";
@import "@/styles/onms-tokens";

.marker-cluster-header-info {
  display: flex;
  line-height: 1.5em;
}

.col {
  flex-grow: 1;
}

.larger-icon {
  font-size: 1.35em;
}

#wrap {
  /*height: calc(100vh - 310px);*/
  height: 340px;
  overflow: auto;
  white-space: nowrap;

  table {
    margin-top: 0px !important;
    font-size: 12px !important;
    @include onms-table;
  }

  thead {
    z-index: 2;
    position: relative;
    background: var(--p-content-background);
  }

  td {
    div.alarm-severity {
      padding: 4px;
      text-align: center;
      font-weight: var($font-semibold);
    }
   }
}
</style>
