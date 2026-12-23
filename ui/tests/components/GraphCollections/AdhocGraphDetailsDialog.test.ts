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
import { mount, RouterLinkStub } from '@vue/test-utils'
import PrimeVue from 'primevue/config'
import { describe, expect, it } from 'vitest'
import AdhocGraphDetailsDialog from '@/components/GraphCollections/AdhocGraphDetailsDialog.vue'
import { EditableGraph } from '@/components/GraphCollections/editableGraph'

const DAY = 24 * 3600 * 1000
const END = Date.UTC(2026, 11, 22, 12, 0, 0)
const FLOW_STATE = 'node=Routers%3Acore1&view=hosts&ifIndex=4'

const timespans = [{ id: '1_day', label: '1 day' }, { id: '7_day', label: '7 day' }]

const flowGraph = (over: Partial<EditableGraph> = {}): EditableGraph => ({
  key: 1, kind: 'flow', title: 'Core hosts', resourceId: null, graphtype: null, timespan: '1_day', flowState: FLOW_STATE,
  flowNodeId: 12, flowWindow: { timespan: '1_day', start: END - DAY, end: END }, ...over
})

// The dialog reads the entry when it opens.
const openDialog = async (graph: EditableGraph) => {
  const wrapper = mount(AdhocGraphDetailsDialog, {
    props: { visible: false, graph, timespans },
    global: {
      plugins: [PrimeVue],
      stubs: { OnmsDialog: { props: ['visible'], template: '<div v-if="visible"><slot /></div>' }, RouterLink: RouterLinkStub }
    }
  })
  await wrapper.setProps({ visible: true })

  return wrapper
}

const flowLink = (wrapper: Awaited<ReturnType<typeof openDialog>>) =>
  wrapper.findAllComponents(RouterLinkStub).find(link => link.attributes('data-test') === 'adhoc-details-flow-graphs')

describe('AdhocGraphDetailsDialog.vue', () => {
  it('opens the Flow Graphs page on the window of the entry, as the cell does', async () => {
    const wrapper = await openDialog(flowGraph())

    expect(flowLink(wrapper)?.props('to')).toEqual({
      path: '/flowgraphs/12',
      query: { view: 'hosts', ifIndex: '4', start: String((END - DAY) / 1000), end: String(END / 1000) }
    })
    expect(wrapper.find('[data-test="adhoc-details-builder"]').exists()).toBe(false)
  })

  it('gives no window for a timespan that the window was not calculated for', async () => {
    const wrapper = await openDialog(flowGraph())

    wrapper.findComponent({ name: 'OnmsSelect' }).vm.$emit('update:modelValue', '7_day')
    await wrapper.vm.$nextTick()
    expect(flowLink(wrapper)?.props('to')).toEqual({ path: '/flowgraphs/12', query: { view: 'hosts', ifIndex: '4' }})

    // an entry that the server did not resolve yet has no window
    const unresolved = await openDialog(flowGraph({ flowWindow: null }))
    expect(flowLink(unresolved)?.props('to')).toEqual({ path: '/flowgraphs/12', query: { view: 'hosts', ifIndex: '4' }})
  })

  it('gives no link for a flow entry whose node the server did not find', async () => {
    const wrapper = await openDialog(flowGraph({ flowNodeId: null }))

    expect(flowLink(wrapper)).toBeUndefined()
  })

  it('applies the title and the timespan, and keeps the selection', async () => {
    const wrapper = await openDialog(flowGraph())

    await wrapper.find('[data-test="adhoc-title"]').setValue('  Edge hosts ')
    wrapper.findComponent({ name: 'OnmsSelect' }).vm.$emit('update:modelValue', '7_day')
    await wrapper.find('[data-test="adhoc-save"]').trigger('click')

    expect(wrapper.emitted('save')?.[0][0]).toMatchObject({ kind: 'flow', title: 'Edge hosts', timespan: '7_day', flowState: FLOW_STATE })
    expect(wrapper.emitted('update:visible')?.[0]).toEqual([false])
  })
})
