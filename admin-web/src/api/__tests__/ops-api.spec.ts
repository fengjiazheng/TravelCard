import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../http', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../http')>()
  return { ...actual, get: vi.fn(), post: vi.fn(), put: vi.fn() }
})

vi.mock('../download', () => ({ downloadFile: vi.fn() }))

import { get, post, put } from '../http'
import { downloadFile } from '../download'
import { createMerchant, fetchMerchants, updateMerchant } from '../merchant'
import { fetchBenefits, saveBenefit } from '../benefit'
import { createVerifyAccount, fetchVerifyAccounts, verifyAccountAction } from '../verifyAccount'
import { fetchVerifyRecords, reviewVerifyRecord, supplementVerifyRecord } from '../verifyRecord'
import { confirmCap, exportStatement, fetchSettlePreview, fetchStatementItems, generateStatements, payStatement, regenerateStatement } from '../settle'
import { createChannel, fetchChannelOrderCodes, fetchChannelOrders, fetchChannels, generateCodes, importRoster, payConfirmChannelOrder, updateChannel, createChannelOrder } from '../channel'
import { fetchParams, updateParam } from '../param'
import { fetchAuditLogs } from '../auditLog'

const mockedGet = vi.mocked(get)
const mockedPost = vi.mocked(post)
const mockedPut = vi.mocked(put)
const mockedDownload = vi.mocked(downloadFile)

beforeEach(() => {
  mockedGet.mockReset().mockResolvedValue({})
  mockedPost.mockReset().mockResolvedValue({})
  mockedPut.mockReset().mockResolvedValue({})
  mockedDownload.mockReset().mockResolvedValue(undefined)
})

describe('api/merchant', () => {
  it('GET / POST / PUT', async () => {
    await fetchMerchants({ pageNo: 1, pageSize: 100 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/merchants', { pageNo: 1, pageSize: 100 })
    await createMerchant({ merchantName: '娘子关景区', tier: 'A' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/merchants', { merchantName: '娘子关景区', tier: 'A' })
    await updateMerchant(1, { merchantName: '娘子关景区', status: 0 })
    expect(mockedPut).toHaveBeenCalledWith('/admin/merchants/1', { merchantName: '娘子关景区', status: 0 })
  })
})

describe('api/benefit', () => {
  it('fetchBenefits 按 merchantId / productId；saveBenefit 带 changeOrderNo / changeEffectiveDate', async () => {
    await fetchBenefits({ merchantId: 1 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/benefits', { merchantId: 1 })
    await saveBenefit({ id: 5, merchantId: 1, productId: 1, benefitType: 1, settlePrice: '20.00', excludeDates: ['2026-10-01~2026-10-07'], changeOrderNo: 'BG001', changeEffectiveDate: '2026-12-01' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/benefits', {
      id: 5,
      merchantId: 1,
      productId: 1,
      benefitType: 1,
      settlePrice: '20.00',
      excludeDates: ['2026-10-01~2026-10-07'],
      changeOrderNo: 'BG001',
      changeEffectiveDate: '2026-12-01',
    })
  })
})

describe('api/verifyAccount', () => {
  it('列表 / 新增 / action', async () => {
    await fetchVerifyAccounts({ pageNo: 1, pageSize: 20, merchantId: 1, role: '', status: '' })
    expect(mockedGet).toHaveBeenCalledWith('/admin/verify-accounts', { pageNo: 1, pageSize: 20, merchantId: 1 })
    await createVerifyAccount({ account: 'nzguest01', realName: '张师傅', merchantId: 1, role: 1 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/verify-accounts', { account: 'nzguest01', realName: '张师傅', merchantId: 1, role: 1 })
    await verifyAccountAction(3, 'reset_pwd')
    expect(mockedPost).toHaveBeenCalledWith('/admin/verify-accounts/3/action', { action: 'reset_pwd' })
    await verifyAccountAction(3, 'disable')
    expect(mockedPost).toHaveBeenCalledWith('/admin/verify-accounts/3/action', { action: 'disable' })
  })
})

describe('api/verifyRecord', () => {
  it('fetchVerifyRecords 只传有值筛选', async () => {
    await fetchVerifyRecords({ pageNo: 1, pageSize: 20, startTime: '2026-11-26 00:00:00', endTime: '2026-11-27 23:59:59', statementId: 7 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/verify-records', { pageNo: 1, pageSize: 20, startTime: '2026-11-26 00:00:00', endTime: '2026-11-27 23:59:59', statementId: 7 })
  })
  it('reviewVerifyRecord：settleExclude / reason / statementId', async () => {
    await reviewVerifyRecord(88123, { settleExclude: 1, reason: '现场无对应游客', statementId: 7 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/verify-records/88123/review', { settleExclude: 1, reason: '现场无对应游客', statementId: 7 })
    await reviewVerifyRecord(88123, { settleExclude: 0 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/verify-records/88123/review', { settleExclude: 0 })
  })
  it('supplementVerifyRecord 字段 + requestId', async () => {
    await supplementVerifyRecord({ cardNo: 'YQ2600003372', merchantId: 3, verifyTime: '2026-11-25 16:20:00', reason: '断网 · 纸质登记表 #037', requestId: 'rid' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/verify-records/supplement', { cardNo: 'YQ2600003372', merchantId: 3, verifyTime: '2026-11-25 16:20:00', reason: '断网 · 纸质登记表 #037', requestId: 'rid' })
  })
})

describe('api/settle', () => {
  it('preview / generate / cap / regenerate / pay / items / export', async () => {
    await fetchSettlePreview('2026-11')
    expect(mockedGet).toHaveBeenCalledWith('/admin/settle/preview', { month: '2026-11' })
    await generateStatements('2026-11', 'rid')
    expect(mockedPost).toHaveBeenCalledWith('/admin/settle/generate', { month: '2026-11', requestId: 'rid' })
    await confirmCap(7, { capDeduction: '-3860.00', adjustments: [{ cardId: 501, amount: '-10.00', reason: 'x' }], requestId: 'rid' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/settle/statements/7/cap', { capDeduction: '-3860.00', adjustments: [{ cardId: 501, amount: '-10.00', reason: 'x' }], requestId: 'rid' })
    await regenerateStatement(7, 'rid')
    expect(mockedPost).toHaveBeenCalledWith('/admin/settle/statements/7/regenerate', { requestId: 'rid' })
    await payStatement(7, { payTime: '2026-12-20 10:00:00', voucherUrl: '/files/v.png' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/settle/statements/7/pay', { payTime: '2026-12-20 10:00:00', voucherUrl: '/files/v.png' })
    await fetchStatementItems(7, { pageNo: 1, pageSize: 20, itemType: 2 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/settle/statements/7/items', { pageNo: 1, pageSize: 20, itemType: 2 })
    await exportStatement(7, '结算明细_娘子关景区_2026-11.xlsx')
    expect(mockedDownload).toHaveBeenCalledWith('/admin/settle/statements/7/export', undefined, '结算明细_娘子关景区_2026-11.xlsx')
  })
})

describe('api/channel', () => {
  it('单位：列表 / 建档 / 编辑', async () => {
    await fetchChannels({ pageNo: 1, pageSize: 20, status: 1 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/channels', { pageNo: 1, pageSize: 20, status: 1 })
    await createChannel({ channelName: '阳泉市总工会', contactName: '李*', contactMobile: '13800005678', unitType: 1 })
    expect(mockedPost).toHaveBeenCalledWith('/admin/channels', { channelName: '阳泉市总工会', contactName: '李*', contactMobile: '13800005678', unitType: 1 })
    await updateChannel(2, { channelName: '阳泉市总工会', contactName: '李*', contactMobile: '13800005678', status: 0 })
    expect(mockedPut).toHaveBeenCalledWith('/admin/channels/2', { channelName: '阳泉市总工会', contactName: '李*', contactMobile: '13800005678', status: 0 })
  })
  it('团购单：代下单 / 收款确认 / 生成兑换码 / 兑换码列表 / 名单导入（multipart + 60 秒）', async () => {
    await createChannelOrder({ channelId: 2, productId: 1, cardQty: 20000, deliverMode: 1, contractFileUrl: '/files/c.pdf', requestId: 'rid' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/channel-orders', { channelId: 2, productId: 1, cardQty: 20000, deliverMode: 1, contractFileUrl: '/files/c.pdf', requestId: 'rid' })
    await payConfirmChannelOrder(5, { payTime: '2026-11-26 10:00:00', payAmount: '1760000.00' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/channel-orders/5/pay-confirm', { payTime: '2026-11-26 10:00:00', payAmount: '1760000.00' })
    await generateCodes(5, { qty: 20000, redeemExpireDate: '2027-03-31', requestId: 'rid' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/channel-orders/5/codes', { qty: 20000, redeemExpireDate: '2027-03-31', requestId: 'rid' })
    await fetchChannelOrderCodes(5, { status: 0, keyword: 'K7', pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/channel-orders/5/codes', { pageNo: 1, pageSize: 20, status: 0, keyword: 'K7' })
    await importRoster(5, new File(['x'], 'roster.xlsx'))
    const [url, body, config] = mockedPost.mock.calls.at(-1)! as [string, FormData, { timeout: number }]
    expect(url).toBe('/admin/channel-orders/5/import')
    expect(body).toBeInstanceOf(FormData)
    expect(body.get('orderId')).toBe('5')
    expect(body.get('file')).toBeInstanceOf(File)
    expect(config.timeout).toBe(60000)
    await fetchChannelOrders({ channelId: 2, pageNo: 1, pageSize: 20 })
    expect(mockedGet).toHaveBeenCalledWith('/admin/channel-orders', { pageNo: 1, pageSize: 20, channelId: 2 })
  })
})

describe('api/param / api/auditLog', () => {
  it('params：列表 / 修改（value + superPassword，key 转义）', async () => {
    await fetchParams()
    expect(mockedGet).toHaveBeenCalledWith('/admin/params')
    await updateParam('card.cap_amount', { value: '33.30', superPassword: 'pw' })
    expect(mockedPost).toHaveBeenCalledWith('/admin/params/card.cap_amount', { value: '33.30', superPassword: 'pw' })
  })
  it('audit logs 筛选参数', async () => {
    await fetchAuditLogs({ pageNo: 1, pageSize: 20, startTime: '2026-11-01 00:00:00', action: 'freeze_card', targetType: 'card', targetId: '12', operatorId: '' })
    expect(mockedGet).toHaveBeenCalledWith('/admin/audit-logs', { pageNo: 1, pageSize: 20, startTime: '2026-11-01 00:00:00', action: 'freeze_card', targetType: 'card', targetId: '12' })
  })
})
