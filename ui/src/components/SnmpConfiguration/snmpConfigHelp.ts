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

import { markRaw } from 'vue'
import SnmpConfigDefaultsHelp from './SnmpConfigDefaultsHelp.vue'
import SnmpConfigDefinitionDetailsHelp from './SnmpConfigDefinitionDetailsHelp.vue'
import SnmpConfigDefinitionsHelp from './SnmpConfigDefinitionsHelp.vue'
import SnmpConfigLookupHelp from './SnmpConfigLookupHelp.vue'
import SnmpConfigProfilesHelp from './SnmpConfigProfilesHelp.vue'
import { PageHelpEntry } from '@/types'

// Help the SNMP Configuration tabs register with the page header (see usePageHelp)
export const LOOKUP_HELP: PageHelpEntry = { title: 'SNMP Lookup', component: markRaw(SnmpConfigLookupHelp) }
export const DEFINITIONS_HELP: PageHelpEntry = { title: 'SNMP Definitions', component: markRaw(SnmpConfigDefinitionsHelp) }
export const DEFAULTS_HELP: PageHelpEntry = { title: 'SNMP Configuration Defaults', component: markRaw(SnmpConfigDefaultsHelp) }
export const PROFILES_HELP: PageHelpEntry = { title: 'SNMP Profiles', component: markRaw(SnmpConfigProfilesHelp) }

// the definition editor, open in the Browse Definitions or Lookup tab
export const DEFINITION_DETAILS_HELP: PageHelpEntry = { title: 'SNMP Definition Details', component: markRaw(SnmpConfigDefinitionDetailsHelp) }
