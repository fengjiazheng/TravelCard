package cn.yqcard.platform.sms;

import cn.yqcard.common.BizException;
import cn.yqcard.common.ErrorCode;
import cn.yqcard.framework.config.YqProperties;
import cn.yqcard.platform.crypto.CryptoService;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;

/**
 * 短信验证码（本期 mock：不真实发送，固定验证码 yq.sms.mock-fixed-code，默认 123456）。
 *
 * <p>频控（文档 7.1）：同一手机号 1 次 / 分钟、10 次 / 天。
 */
@Service
public class SmsService {
    public static final String SCENE_CHANNEL_LOGIN = "channel_login";
    public static final String SCENE_PRIVACY_DELETE = "privacy_delete";
    private static final int CODE_TTL_MINUTES = 5;

    private final SmsCodeMapper mapper;
    private final CryptoService crypto;
    private final YqProperties properties;
    private final SecureRandom random = new SecureRandom();

    public SmsService(SmsCodeMapper mapper, CryptoService crypto, YqProperties properties) {
        this.mapper = mapper;
        this.crypto = crypto;
        this.properties = properties;
    }

    /** 发送验证码；返回有效期（分钟）。频控不满足抛 1001。 */
    public int issue(String scene, String mobile, String ip) {
        if (!cn.yqcard.common.Yq.IdCards.isValidMobile(mobile)) {
            throw BizException.param("手机号格式错误");
        }
        String tail = cn.yqcard.common.Yq.Masks.tail(mobile, 4);
        LocalDateTime now = LocalDateTime.now();
        long lastMinute = mapper.selectCount(new LambdaQueryWrapper<SmsCodeEntity>()
                .eq(SmsCodeEntity::getMobileTail, tail)
                .eq(SmsCodeEntity::getScene, scene)
                .ge(SmsCodeEntity::getCreateTime, now.minusMinutes(1)));
        if (lastMinute >= 1) {
            throw BizException.param("发送过于频繁，请 60 秒后再试");
        }
        long today = mapper.selectCount(new LambdaQueryWrapper<SmsCodeEntity>()
                .eq(SmsCodeEntity::getMobileTail, tail)
                .eq(SmsCodeEntity::getScene, scene)
                .ge(SmsCodeEntity::getCreateTime, now.minusHours(24)));
        if (today >= 10) {
            throw BizException.param("今日发送次数已达上限，请明天再试");
        }
        String code = properties.getSms().isMock()
                ? properties.getSms().getMockFixedCode()
                : String.format("%06d", random.nextInt(1_000_000));
        SmsCodeEntity e = new SmsCodeEntity();
        e.setMobile(crypto.encrypt(mobile));
        e.setMobileTail(tail);
        e.setScene(scene);
        e.setCodeHash(crypto.sha256Hex(code));
        e.setExpireTime(now.plusMinutes(CODE_TTL_MINUTES));
        e.setIp(ip);
        e.setCreateTime(now);
        mapper.insert(e);
        return CODE_TTL_MINUTES;
    }

    /** 校验验证码；成功后置为已使用。错误或过期抛 2003。 */
    public void verify(String scene, String mobile, String code) {
        if (code == null || code.isBlank()) {
            throw new BizException(ErrorCode.SMS_CODE_INVALID);
        }
        String tail = cn.yqcard.common.Yq.Masks.tail(mobile, 4);
        SmsCodeEntity e = mapper.selectOne(new LambdaQueryWrapper<SmsCodeEntity>()
                .eq(SmsCodeEntity::getMobileTail, tail)
                .eq(SmsCodeEntity::getScene, scene)
                .isNull(SmsCodeEntity::getUsedTime)
                .orderByDesc(SmsCodeEntity::getId)
                .last("limit 1"));
        if (e == null || e.getExpireTime().isBefore(LocalDateTime.now())
                || !crypto.decrypt(e.getMobile()).equals(mobile)
                || !e.getCodeHash().equals(crypto.sha256Hex(code.trim()))) {
            throw new BizException(ErrorCode.SMS_CODE_INVALID);
        }
        e.setUsedTime(LocalDateTime.now());
        mapper.updateById(e);
    }
}

@Data
@TableName("t_sms_code")
class SmsCodeEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String mobile;
    private String mobileTail;
    private String scene;
    private String codeHash;
    private LocalDateTime expireTime;
    private LocalDateTime usedTime;
    private String ip;
    private LocalDateTime createTime;
}

@Mapper
interface SmsCodeMapper extends BaseMapper<SmsCodeEntity> {
}
