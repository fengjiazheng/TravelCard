// 文件上传（文档 7.2.5 #98：multipart POST /upload，bizType ∈ student_verify / contract / voucher / merchant）。
// 用 wx.uploadFile（不是 request.js 的 JSON post）；模块顶层不引用 wx。
const config = require('../utils/config')
const auth = require('../utils/auth')
const { ApiError } = require('../utils/request')

/**
 * @param {string} filePath 临时文件路径
 * @param {string} bizType 业务类型
 * @returns {Promise<{url: string, expiresIn?: number}>} 上传后的访问地址（签名链接，带时效）
 */
function uploadFile(filePath, bizType) {
  return new Promise((resolve, reject) => {
    const token = auth.getToken()
    const header = { Authorization: token ? 'Bearer ' + token : '' }
    wx.uploadFile({
      url: config.apiBase + '/upload',
      filePath,
      name: 'file',
      formData: { bizType },
      header,
      timeout: 30000,
      success(res) {
        let body = null
        try {
          body = typeof res.data === 'string' ? JSON.parse(res.data) : res.data
        } catch (e) {
          body = null
        }
        const ok = res.statusCode >= 200 && res.statusCode < 300 && body && typeof body === 'object' && typeof body.code === 'number'
        if (!ok) {
          reject(new ApiError(-1, '上传失败，请重试'))
          return
        }
        if (body.code === 0) resolve(body.data)
        else reject(new ApiError(body.code, body.msg, body.traceId))
      },
      fail() {
        reject(new ApiError(-1, '网络异常，请检查网络'))
      },
    })
  })
}

module.exports = { uploadFile }
