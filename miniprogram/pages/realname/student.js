// U4a 学生证上传（navigateTo，参数 cardId、orderNo）：文档 4.1 U4a。
// 1~2 张照片；长边 > 1600px 先压缩到长边 1600，再 POST /upload（bizType=student_verify）取 URL，最后 POST /cards/{id}/student-verify。
const { getOrder } = require('../../api/order')
const { uploadFile } = require('../../api/upload')
const { studentVerify } = require('../../api/holder')
const { toast, errorText, ensureLogin } = require('../../common/ui')
const { formatMoney } = require('../../utils/format')

const MAX_IMAGES = 2
const LONG_SIDE = 1600

function promisify(api, options) {
  return new Promise((resolve, reject) => {
    api(Object.assign({}, options, { success: resolve, fail: reject }))
  })
}

Page({
  data: {
    cardId: '',
    orderNo: '',
    loading: true,
    order: null,
    images: [],
    uploading: false,
    submitting: false,
    steps: [
      { name: '实名', state: 'done' },
      { name: '上传学生证', state: 'current' },
      { name: '人工审核', state: '' },
      { name: '激活', state: '' },
    ],
  },

  onLoad(query) {
    const q = query || {}
    this.setData({ cardId: q.cardId || '', orderNo: q.orderNo || '' })
    ensureLogin()
      .then(() => this.loadOrder())
      .catch(() => this.setData({ loading: false }))
  },

  // 订单信息：orderNo 缺省或接口失败时隐藏，不阻断上传
  loadOrder() {
    if (!this.data.orderNo) {
      this.setData({ loading: false })
      return Promise.resolve()
    }
    return getOrder(this.data.orderNo)
      .then((o) => {
        const card = o && Array.isArray(o.cards) && o.cards.length ? o.cards[0] : {}
        const holder = (o && (o.holderMask || o.holderName)) || card.holderMask || card.holderName || ''
        this.setData({
          loading: false,
          order: {
            orderNo: o.orderNo || this.data.orderNo,
            holder,
            payAmountText: o.payAmount !== undefined && o.payAmount !== null ? formatMoney(o.payAmount) : '',
          },
        })
      })
      .catch(() => this.setData({ loading: false, order: null }))
  },

  chooseCamera() {
    this.choose('camera')
  },

  chooseAlbum() {
    this.choose('album')
  },

  choose(source) {
    const remain = MAX_IMAGES - this.data.images.length
    if (remain <= 0 || this.data.uploading) {
      if (this.data.uploading) toast('照片上传中，请稍候')
      return
    }
    wx.chooseMedia({
      count: remain,
      mediaType: ['image'],
      sourceType: [source],
      sizeType: ['compressed'],
      success: (res) => {
        const files = (res && res.tempFiles) || []
        files.forEach((f) => {
          if (f && f.tempFilePath) this.addImage(f.tempFilePath)
        })
      },
    })
  },

  // 选中后：取宽高 → 长边 > 1600 压缩 → 上传
  addImage(path) {
    if (this.data.images.length >= MAX_IMAGES) return
    const images = this.data.images.concat([{ path, url: '', status: 'uploading' }])
    this.setData({ images, uploading: true })
    this.prepare(path)
      .then((local) => uploadFile(local, 'student_verify'))
      .then((res) => {
        this.patchImage(path, { url: (res && res.url) || '', status: 'done' })
      })
      .catch((err) => {
        this.patchImage(path, { status: 'failed' })
        toast(errorText(err))
      })
      .then(() => {
        const list = this.data.images
        this.setData({ uploading: list.some((img) => img.status === 'uploading') })
      })
  },

  prepare(path) {
    return promisify(wx.getImageInfo, { src: path }).then(
      (info) => {
        const w = Number(info.width) || 0
        const h = Number(info.height) || 0
        const long = Math.max(w, h)
        if (long <= LONG_SIDE || !w || !h) return path
        const ratio = LONG_SIDE / long
        const options = {
          src: path,
          quality: 80,
          compressedWidth: Math.round(w * ratio),
          compressedHeight: Math.round(h * ratio),
        }
        // 旧基础库不支持 compressedWidth/Height 时退化为只传 quality
        return promisify(wx.compressImage, options).catch(() => promisify(wx.compressImage, { src: path, quality: 80 })).then((res) => (res && res.tempFilePath) || path)
      },
      () => path,
    )
  },

  patchImage(path, patch) {
    const images = this.data.images.map((img) => (img.path === path ? Object.assign({}, img, patch) : img))
    this.setData({ images })
  },

  removeImage(e) {
    const index = Number(e.currentTarget.dataset.index)
    if (this.data.uploading) {
      toast('照片上传中，请稍候')
      return
    }
    const images = this.data.images.filter((img, i) => i !== index)
    this.setData({ images })
  },

  previewImage(e) {
    const index = Number(e.currentTarget.dataset.index)
    const urls = this.data.images.map((img) => img.path)
    wx.previewImage({ current: urls[index], urls })
  },

  submit() {
    if (this.data.submitting) return
    const images = this.data.images
    if (!images.length) {
      toast('请先添加学生证照片')
      return
    }
    if (this.data.uploading) {
      toast('照片上传中，请稍候')
      return
    }
    const urls = images.filter((img) => img.status === 'done' && img.url).map((img) => img.url)
    if (urls.length !== images.length) {
      toast('有照片上传失败，请删除后重新上传')
      return
    }
    this.setData({ submitting: true })
    ensureLogin()
      .then(() => studentVerify(this.data.cardId, urls))
      .then((res) => {
        this.setData({ submitting: false })
        toast('已提交审核，1~2 个工作日内出结果')
        setTimeout(() => wx.redirectTo({ url: '/pages/order/list?status=pending' }), 600)
      })
      .catch((err) => {
        this.setData({ submitting: false })
        toast(errorText(err))
      })
  },
})
