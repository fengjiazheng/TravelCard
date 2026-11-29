package cn.yqcard.card.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 实名信息 t_card_holder（文档 6.3.3，敏感信息加密存储）。
 *
 * <p>real_name / id_card_enc / mobile 存的是 CryptoService.encrypt 的密文；检索用 id_card_hash（SHA-256）
 * 与 mobile_tail；展示用 id_card_head / id_card_tail。明文只允许出现在入参对象里，禁止打日志、禁止写审计。
 */
@Data
@TableName("t_card_holder")
public class CardHolderEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 姓名（AES-256 加密存储） */
    private String realName;
    /** 身份证号密文（AES-256，含 IV） */
    private String idCardEnc;
    /** 身份证号 SHA-256 摘要，唯一索引 uk_id_card_hash，用于唯一性校验与行锁 */
    private String idCardHash;
    /** 前 4 位明文，仅用于展示「1403 ********** 1234」 */
    private String idCardHead;
    /** 后 4 位明文，用于展示与客服检索 */
    private String idCardTail;
    /** 手机号（AES-256 加密存储） */
    private String mobile;
    /** 手机号后 4 位，用于检索 */
    private String mobileTail;
    /** 1 成人 2 学生 3 儿童 */
    private Integer holderType;
    /** 学生证核验 0 待审 1 通过 2 驳回（非学生卡恒为 1） */
    private Integer verifyStatus;
    /** 学生证照片 URL（多张逗号分隔） */
    private String verifyImg;
    /** 审核时间 */
    private LocalDateTime verifyTime;
    private String verifyRejectReason;
    /** 个人信息授权 1 已同意 0 已撤回 */
    private Integer authStatus;
    /** 单独同意《个人信息处理授权》的时间 */
    private LocalDateTime authTime;
    /** 删除申请 0 正常 1 删除申请中 2 已删除 */
    private Integer deleteStatus;
    /** 绑定微信 openid */
    private String openid;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
