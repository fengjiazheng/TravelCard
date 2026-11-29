import { afterEach, describe, expect, it, vi } from 'vitest'
import { safeFilename, saveBlob, statementExportFilename } from '../download'

describe('download', () => {
  afterEach(() => {
    document.body.innerHTML = ''
    vi.restoreAllMocks()
  })

  it('safeFilename 替换非法字符', () => {
    expect(safeFilename('娘子关/景区:2026-11')).toBe('娘子关_景区_2026-11')
  })

  it('statementExportFilename：结算明细_{景区}_{月份}_v{版本}.xlsx，缺字段省略', () => {
    expect(statementExportFilename({ merchantName: '娘子关景区', settleMonth: '2026-11', version: 2 })).toBe('结算明细_娘子关景区_2026-11_v2.xlsx')
    expect(statementExportFilename({ settleMonth: '2026-11' })).toBe('结算明细_2026-11.xlsx')
  })

  it('saveBlob：createObjectURL + <a download> + click + revokeObjectURL', () => {
    const createObjectURL = vi.fn(() => 'blob:mock')
    const revokeObjectURL = vi.fn()
    Object.defineProperty(URL, 'createObjectURL', { value: createObjectURL, configurable: true })
    Object.defineProperty(URL, 'revokeObjectURL', { value: revokeObjectURL, configurable: true })
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    saveBlob(new Blob(['x']), 'a.xlsx')
    expect(createObjectURL).toHaveBeenCalledTimes(1)
    expect(click).toHaveBeenCalledTimes(1)
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:mock')
    expect(document.querySelector('a')).toBeNull()
  })
})
