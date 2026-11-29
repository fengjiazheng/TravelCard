// 倒计时环组件（U6 动态码页用）：canvas 2D 画圆环，剩余秒数居中显示（招牌数字）；remain ≤ warnAt 时用 warnColor（最后 5 秒变红）。
// props：total（秒）、remain（秒）、warnAt（默认 5）、size（px）、color、warnColor、trackColor、textColor、textSize（rpx）。
Component({
  properties: {
    total: { type: Number, value: 30 },
    remain: { type: Number, value: 0 },
    warnAt: { type: Number, value: 5 },
    size: { type: Number, value: 72 },
    color: { type: String, value: '#1C2F36' },
    warnColor: { type: String, value: '#B3261E' },
    trackColor: { type: String, value: '#E3E8E9' },
    textColor: { type: String, value: '#1C2F36' },
    textSize: { type: Number, value: 40 },
  },

  observers: {
    'remain, total, warnAt, size, color, warnColor, trackColor'() {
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
      const total = Number(this.data.total) || 0
      const remain = Number(this.data.remain) || 0
      const warnAt = Number(this.data.warnAt)
      const size = Number(this.data.size) || 72
      const warn = remain <= warnAt
      const mainColor = warn ? this.data.warnColor || '#B3261E' : this.data.color || '#1C2F36'
      const trackColor = this.data.trackColor || '#E3E8E9'
      const ratio = total > 0 ? Math.max(0, Math.min(1, remain / total)) : 0
      this.createSelectorQuery()
        .select('#ring')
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
          ctx.clearRect(0, 0, px, px)
          const c = px / 2
          const lineWidth = Math.max(2, Math.round(px * 0.05))
          const r = c - lineWidth / 2 - Math.round(px * 0.02)
          ctx.lineWidth = lineWidth
          ctx.lineCap = 'round'
          // 背景环
          ctx.strokeStyle = trackColor
          ctx.beginPath()
          ctx.arc(c, c, r, 0, Math.PI * 2)
          ctx.stroke()
          // 进度弧（从 12 点方向顺时针）
          if (ratio > 0) {
            ctx.strokeStyle = mainColor
            ctx.beginPath()
            ctx.arc(c, c, r, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * ratio)
            ctx.stroke()
          }
        })
    },
  },
})
