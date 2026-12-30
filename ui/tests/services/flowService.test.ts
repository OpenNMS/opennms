import { describe, it, expect, vi, beforeEach } from 'vitest'
import { rest } from '@/services/axiosInstances'
import { getFlowDscpValues, getFlowExporter, getFlowExporters, getFlowGraphUrl, getFlowSeries, getFlowSummary } from '@/services/flowService'

vi.mock('@/services/axiosInstances', () => ({ rest: { get: vi.fn() }}))

describe('getFlowGraphUrl', () => {
  beforeEach(() => vi.clearAllMocks())

  // The endpoint takes one interface at a time -- there is no bulk form.
  it('asks for one interface of one node', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: { flowGraphUrl: 'http://grafana:3000/d/flows' }} as never)

    await getFlowGraphUrl('42', 14)

    expect(rest.get).toHaveBeenCalledWith('/flows/flowGraphUrl', {
      params: { exporterNode: '42', ifIndex: 14 }
    })
  })

  // The URL points at a separate tool, so it comes back absolute and must not be prefixed with
  // the OpenNMS baseHref.
  it('returns the resolved URL untouched', async () => {
    const flowGraphUrl = 'http://grafana:3000/dashboard/flows?node=42&interface=14'
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: { flowGraphUrl }} as never)

    expect(await getFlowGraphUrl('42', 14)).toBe(flowGraphUrl)
  })

  // flowGraphUrl is unconfigured by default: getFlowGraphUrlInfo returns null, which reaches the
  // client as 204 with no body.
  it('returns an empty string when the server has no flowGraphUrl configured', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 204, data: '' } as never)

    expect(await getFlowGraphUrl('42', 14)).toBe('')
  })

  it('returns an empty string for a 200 carrying no URL', async () => {
    vi.mocked(rest.get).mockResolvedValue({ status: 200, data: {}} as never)

    expect(await getFlowGraphUrl('42', 14)).toBe('')
  })

  // "Not configured" and "the lookup failed" are different things to tell the user, so a failure
  // is not flattened into the empty-URL case here.
  it('propagates a request failure', async () => {
    vi.mocked(rest.get).mockRejectedValue(new Error('404'))

    await expect(getFlowGraphUrl('42', 14)).rejects.toThrow('404')
  })
})

describe('flow data', () => {
  beforeEach(() => {
    vi.mocked(rest.get).mockReset()
  })

  const query = { exporterNode: '42', ifIndex: 14, start: 1000, end: 2000, dscp: [0, 46], topN: 10, includeOther: true }

  it('asks for the series of a ranked dimension with N, includeOther and the step', async () => {
    const data = { start: 1000, end: 2000, columns: [], timestamps: [], values: [] }
    vi.mocked(rest.get).mockResolvedValue({ data } as never)

    const result = await getFlowSeries('applications', query, 60000)

    expect(rest.get).toHaveBeenCalledWith('/flows/applications/series', {
      params: { exporterNode: '42', ifIndex: 14, start: 1000, end: 2000, dscp: [0, 46], N: 10, includeOther: true, step: 60000 },
      paramsSerializer: { indexes: null }
    })
    expect(result).toMatchObject({ success: true, payload: data })
  })

  // The dscp endpoints have no ranking. The filters with no value are left out of the request.
  it('sends no N or includeOther for the dscp dimension, and no empty filters', async () => {
    vi.mocked(rest.get).mockResolvedValue({ data: { headers: [], rows: [] }} as never)

    await getFlowSummary('dscp', { exporterNode: '42', start: 1000, end: 2000, dscp: [], topN: 10, includeOther: true })

    expect(rest.get).toHaveBeenCalledWith('/flows/dscp', {
      params: { exporterNode: '42', ifIndex: undefined, start: 1000, end: 2000, dscp: undefined },
      paramsSerializer: { indexes: null }
    })
  })

  it('does not send includeOther=false', async () => {
    vi.mocked(rest.get).mockResolvedValue({ data: { headers: [], rows: [] }} as never)

    await getFlowSummary('hosts', { ...query, includeOther: false })

    expect(vi.mocked(rest.get).mock.calls[0][1]?.params).toMatchObject({ N: 10, includeOther: undefined })
  })

  it.each(['conversations', 'hosts'] as const)('asks for the address with the hostname for %s', async (dimension) => {
    vi.mocked(rest.get).mockResolvedValue({ data: {}})

    await getFlowSeries(dimension, query, 60000)
    await getFlowSummary(dimension, query)

    expect(vi.mocked(rest.get).mock.calls.map(call => (call[1]?.params as Record<string, unknown>).hostname_mode)).toEqual(['append', 'append'])
  })

  it.each(['applications', 'dscp'] as const)('sends no hostname mode for %s', async (dimension) => {
    vi.mocked(rest.get).mockResolvedValue({ data: {}})

    await getFlowSeries(dimension, query, 60000)

    expect(vi.mocked(rest.get).mock.calls[0][1]?.params).not.toHaveProperty('hostname_mode')
  })

  it('loads the interfaces of an exporter and its DSCP values', async () => {
    vi.mocked(rest.get).mockResolvedValueOnce({ data: { id: 42, interface: [{ index: 14, name: 'eth0' }] }} as never)
    vi.mocked(rest.get).mockResolvedValueOnce({ data: [0, 46] } as never)

    expect((await getFlowExporter(42)).payload?.interface).toEqual([{ index: 14, name: 'eth0' }])
    expect((await getFlowDscpValues({ exporterNode: 42, start: 1, end: 2 })).payload).toEqual([0, 46])
    expect(vi.mocked(rest.get).mock.calls.map(c => c[0])).toEqual(['/flows/exporters/42', '/flows/dscp/enumerate'])
  })

  it('lists the nodes that have flows', async () => {
    vi.mocked(rest.get).mockResolvedValue({ data: [{ id: 1, label: 'rtr-1' }] })

    expect((await getFlowExporters()).payload).toEqual([{ id: 1, label: 'rtr-1' }])
    expect(rest.get).toHaveBeenCalledWith('/flows/exporters')
  })

  it('reads a response with no list as no nodes, and reports a failure', async () => {
    vi.mocked(rest.get).mockResolvedValueOnce({ data: '' })
    expect(await getFlowExporters()).toMatchObject({ success: true, payload: [] })

    vi.mocked(rest.get).mockRejectedValueOnce({ response: { status: 500 }})
    expect(await getFlowExporters()).toMatchObject({ success: false, message: 'Could not load the nodes that have flows.', status: 500 })
  })

  it('reports a failure with the explanation of the server, or a fallback', async () => {
    vi.mocked(rest.get).mockRejectedValueOnce({
      response: { status: 400, data: 'Time range is required.', headers: { 'content-type': 'text/plain' }}
    })
    vi.mocked(rest.get).mockRejectedValueOnce({ response: { status: 500, data: '<html>error</html>' }})

    expect(await getFlowSeries('hosts', query, 60000)).toMatchObject({ success: false, message: 'Time range is required.', status: 400 })
    expect(await getFlowSummary('hosts', query)).toMatchObject({ success: false, message: 'Could not load the flow summary.', status: 500 })
  })
})
