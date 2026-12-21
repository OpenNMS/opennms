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

const getOrCreateLegendList = (id: string) => {
  const legendContainer = document.getElementById(id)

  if (!legendContainer) {
    return
  }

  let listContainer = legendContainer.querySelector('ul')

  if (!listContainer) {
    listContainer = document.createElement('ul')
    listContainer.style.display = 'inline-block'
    listContainer.style.margin = '0'
    listContainer.style.padding = '0'

    legendContainer.appendChild(listContainer)
  }

  return listContainer
}

/**
 * Shows only one dataset and hides all the others. When that dataset is already the only one
 * shown, all datasets are shown again. This is what a click on a legend item does in Grafana.
 */
const showOnly = (chart: any, datasetIndex: number) => {
  const indexes: number[] = chart.data.datasets.map((_: unknown, index: number) => index)
  const alreadyAlone = indexes.every(index => chart.isDatasetVisible(index) === (index === datasetIndex))

  indexes.forEach(index => chart.setDatasetVisibility(index, alreadyAlone || index === datasetIndex))
}

const HtmlLegendPlugin = {
  id: 'htmlLegend',
  afterUpdate(chart: any, args: any, options: any) {
    const ul = getOrCreateLegendList(options.containerID)

    if (!ul) {
      return
    }

    // Remove old legend items
    while (ul.firstChild) {
      ul.firstChild.remove()
    }

    // Reuse the built-in legendItems generator
    const items = chart.options.plugins.legend.labels.generateLabels(chart)

    items.forEach((item: any) => {
      const li = document.createElement('li')
      li.style.alignItems = 'left'
      li.style.cursor = 'pointer'
      li.style.display = 'inline-block'
      li.style.marginLeft = '10px'

      li.title = 'Click to hide or show. Ctrl+click, Cmd+click or Shift+click to show only this one.'
      li.style.userSelect = 'none'
      // Shift+click would extend a text selection from the last caret position to this item.
      li.onmousedown = (event: MouseEvent) => {
        if (event.shiftKey) {
          event.preventDefault()
        }
      }

      li.onclick = (event: MouseEvent) => {
        if (event.ctrlKey || event.metaKey || event.shiftKey) {
          showOnly(chart, item.datasetIndex)
        } else {
          chart.setDatasetVisibility(item.datasetIndex, !chart.isDatasetVisible(item.datasetIndex))
        }

        chart.update()
      }

      // Color box
      const boxSpan = document.createElement('span')
      boxSpan.style.background = item.fillStyle
      boxSpan.style.borderColor = item.strokeStyle
      boxSpan.style.borderWidth = item.lineWidth + 'px'
      boxSpan.style.display = 'inline-block'
      boxSpan.style.height = '15px'
      boxSpan.style.marginRight = '10px'
      boxSpan.style.marginBottom = '-2px'
      boxSpan.style.width = '15px'

      // Text
      const textContainer = document.createElement('p')
      textContainer.style.color = item.fontColor
      textContainer.style.margin = '0'
      textContainer.style.padding = '0'
      textContainer.style.textDecoration = item.hidden ? 'line-through' : ''
      textContainer.style.display = 'inline-block'
      textContainer.style.whiteSpace = 'pre'
      textContainer.innerText = item.text

      const linebreak = document.createElement('br')

      li.appendChild(boxSpan)
      li.appendChild(textContainer)
      ul.appendChild(li)
      if (item.text.split('\n')[1] !== undefined) {
        ul.append(linebreak)
      }
    })
  }
}

export default HtmlLegendPlugin
