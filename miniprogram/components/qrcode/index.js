// 二维码组件：canvas 2D 直接绘制，内置纯 JS QR 编码器（qrcode-encoder.js）。
// 不生成临时图片路径（文档 4.5.1 第 6 条：图片不落在可保存的临时路径）。
// props：value（内容）、size（px）、dark / light（模块色 / 底色）、margin（quiet zone 模块数）。
const { encode } = require('./qrcode-encoder')

Component({
  properties: {
    value: { type: String, value: '' },
    size: { type: Number, value: 240 },
    dark: { type: String, value: '#000000' },
    light: { type: String, value: '#FFFFFF' },
    margin: { type: Number, value: 2 },
  },

  data: {
    error: '',
  },

  observers: {
    'value, size, dark, light, margin'() {
      this.redraw()
    },
  },

  lifetimes: {
    attached() {
      this._ready = false
    },
    ready() {
      this._ready = true
      this.redraw()
    },
  },

  methods: {
    redraw() {
      if (!this._ready) return
      const value = this.data.value
      if (!value) {
        if (this.data.error) this.setData({ error: '' })
        return
      }
      let q
      try {
        q = encode(value, { ecc: 'M' })
      } catch (e) {
        this.setData({ error: '内容过长，无法生成二维码' })
        return
      }
      if (this.data.error) this.setData({ error: '' })
      const size = Number(this.data.size) || 240
      const margin = Math.max(0, Number(this.data.margin) || 0)
      const dark = this.data.dark || '#000000'
      const light = this.data.light || '#FFFFFF'
      this.createSelectorQuery()
        .select('#qr')
        .fields({ node: true, size: true })
        .exec((res) => {
          const node = res && res[0] && res[0].node
          if (!node) return
          let dpr = 2
          try {
            dpr = wx.getWindowInfo().pixelRatio || 2
          } catch (e) {
            dpr = 2
          }
          const px = Math.round(size * dpr)
          node.width = px
          node.height = px
          const ctx = node.getContext('2d')
          const total = q.size + margin * 2
          // 每个模块的边界取整到设备像素，避免相邻模块之间出现缝隙或溢出
          const bounds = []
          for (let i = 0; i <= total; i++) bounds.push(Math.round((i * px) / total))
          ctx.fillStyle = light
          ctx.fillRect(0, 0, px, px)
          ctx.fillStyle = dark
          for (let y = 0; y < q.size; y++) {
            const row = q.modules[y]
            const y0 = bounds[y + margin]
            const h = bounds[y + margin + 1] - y0
            for (let x = 0; x < q.size; x++) {
              if (!row[x]) continue
              const x0 = bounds[x + margin]
              const w = bounds[x + margin + 1] - x0
              ctx.fillRect(x0, y0, w, h)
            }
          }
        })
    },
  },
})
