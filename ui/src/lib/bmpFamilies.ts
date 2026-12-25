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


/**
 * How the address families that are not made of prefixes are shown. An entry of such a family has
 * the fields its family gives it; a view names those worth a column and those worth a filter.
 *
 * To show another address family, add a view for it here.
 */
export interface BmpFamilyView {
  /** The name the entries are stored by */
  family: string
  label: string
  columns: { field: string, header: string }[]
  filters: { field: string, label: string, placeholder?: string }[]
  /** The fields that may hold an address of the device an entry is about, to show its node */
  nodeBy?: string[]
  empty: string
}

export interface BmpFamilyTab {
  value: string
  label: string
  views: BmpFamilyView[]
}

const evpn: BmpFamilyView = {
  family: 'evpn',
  label: 'EVPN routes',
  columns: [
    { field: 'typeName', header: 'Type' },
    { field: 'rd', header: 'Route distinguisher' },
    { field: 'mac', header: 'MAC address' },
    { field: 'ip', header: 'IP address' },
    { field: 'prefix', header: 'Prefix' },
    { field: 'originator', header: 'Originating router' },
    { field: 'esi', header: 'Ethernet segment' },
    { field: 'ethernetTag', header: 'Ethernet tag' },
    { field: 'vni', header: 'VNI' },
    { field: 'l3vni', header: 'L3 VNI' },
    { field: 'label', header: 'Label' }
  ],
  filters: [
    { field: 'mac', label: 'MAC address', placeholder: '00:1b:21:3c:4d:5e' },
    { field: 'ip', label: 'IP address' },
    { field: 'vni', label: 'VNI' },
    { field: 'rd', label: 'Route distinguisher', placeholder: '65000:100' }
  ],
  empty: 'No EVPN routes were found.'
}

const linkStateNodes: BmpFamilyView = {
  family: 'ls-node',
  label: 'Nodes',
  columns: [
    { field: 'name', header: 'Name' },
    { field: 'igpRouterId', header: 'IGP router ID' },
    { field: 'routerId', header: 'Router ID' },
    { field: 'protocol', header: 'Protocol' },
    { field: 'asn', header: 'AS' },
    { field: 'isisAreaId', header: 'IS-IS area' },
    { field: 'ospfAreaId', header: 'OSPF area' },
    { field: 'srgbBase', header: 'SRGB base' },
    { field: 'srgbRange', header: 'SRGB size' }
  ],
  filters: [
    { field: 'name', label: 'Name' },
    { field: 'igpRouterId', label: 'IGP router ID', placeholder: '0000.0000.0001' }
  ],
  nodeBy: ['routerId', 'routerIdV6', 'igpRouterId'],
  empty: 'No nodes were found.'
}

const linkStateLinks: BmpFamilyView = {
  family: 'ls-link',
  label: 'Links',
  columns: [
    { field: 'localIgpRouterId', header: 'From' },
    { field: 'remoteIgpRouterId', header: 'To' },
    { field: 'interfaceAddress', header: 'Interface address' },
    { field: 'neighborAddress', header: 'Neighbor address' },
    { field: 'protocol', header: 'Protocol' },
    { field: 'igpMetric', header: 'IGP metric' },
    { field: 'teMetric', header: 'TE metric' },
    { field: 'maxBandwidth', header: 'Bandwidth (bit/s)' },
    { field: 'srlg', header: 'Shared risk groups' },
    { field: 'adjacencySids', header: 'Adjacency SIDs' }
  ],
  filters: [
    { field: 'localIgpRouterId', label: 'From', placeholder: '0000.0000.0001' },
    { field: 'remoteIgpRouterId', label: 'To' }
  ],
  empty: 'No links were found.'
}

const linkStatePrefixes: BmpFamilyView = {
  family: 'ls-prefix',
  label: 'Prefixes',
  columns: [
    { field: 'prefix', header: 'Prefix' },
    { field: 'igpRouterId', header: 'Node' },
    { field: 'protocol', header: 'Protocol' },
    { field: 'metric', header: 'Metric' },
    { field: 'prefixSids', header: 'Prefix SIDs' }
  ],
  filters: [
    { field: 'prefix', label: 'Prefix', placeholder: '10.0.0.1/32' },
    { field: 'igpRouterId', label: 'Node' }
  ],
  empty: 'No prefixes were found.'
}

export const BMP_FAMILY_TABS: BmpFamilyTab[] = [
  { value: 'evpn', label: 'EVPN', views: [evpn] },
  { value: 'link-state', label: 'Link State', views: [linkStateNodes, linkStateLinks, linkStatePrefixes] }
]
