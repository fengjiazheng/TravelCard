package cn.yqcard.platform.notify;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 通知发送（本期全部为 mock：微信订阅消息 / 短信 / 运营告警只写 t_notify_log，不真实发送）。
 *
 * <p>各模块在业务动作完成后调用对应方法；文案模板见开发文档附录 D.1、D.2。
 * 接入真实通道时只需替换本类实现，调用方不变。
 */
@Service
public class NotifyService {
    public static final String CHANNEL_SUBSCRIBE = "subscribe";
    public static final String CHANNEL_SMS = "sms";
    public static final String CHANNEL_ALERT = "alert";

    private final NotifyLogMapper mapper;

    public NotifyService(NotifyLogMapper mapper) {
        this.mapper = mapper;
    }

    /** 微信订阅消息。openid 为持卡人 openid；params 为模板字段（key=字段名）。 */
    public void subscribe(String scene, String openid, String title, Map<String, Object> params,
                          String bizType, String bizId) {
        write(CHANNEL_SUBSCRIBE, scene, openid, title, render(params), bizType, bizId);
    }

    /** 短信。receiver 传手机号后 4 位或加密串均可（日志里不留明文手机号）。 */
    public void sms(String scene, String receiver, String content, String bizType, String bizId) {
        write(CHANNEL_SMS, scene, receiver, null, content, bizType, bizId);
    }

    /** 运营 / 技术告警（刷单、开卡失败、定时任务失败等）。 */
    public void alert(String type, String detail) {
        write(CHANNEL_ALERT, type, "ops-oncall", null, detail, null, null);
    }

    private void write(String channel, String scene, String receiver, String title, String content,
                       String bizType, String bizId) {
        NotifyLogEntity e = new NotifyLogEntity();
        e.setChannel(channel);
        e.setScene(scene);
        e.setReceiver(receiver == null ? "" : receiver);
        e.setTitle(title);
        e.setContent(content);
        e.setStatus(1);
        e.setBizType(bizType);
        e.setBizId(bizId);
        e.setCreateTime(LocalDateTime.now());
        mapper.insert(e);
    }

    private static String render(Map<String, Object> params) {
        if (params == null || params.isEmpty()) {
            return null;
        }
        Map<String, Object> sorted = new TreeMap<>(params);
        return sorted.entrySet().stream()
                .map(en -> en.getKey() + "=" + en.getValue())
                .collect(Collectors.joining("\n"));
    }

    /** 便捷构造有序参数。 */
    public static Map<String, Object> params(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}

@Data
@TableName("t_notify_log")
class NotifyLogEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String channel;
    private String scene;
    private String receiver;
    private String title;
    private String content;
    private Integer status;
    private String errorMsg;
    private String bizType;
    private String bizId;
    private LocalDateTime createTime;
}

@Mapper
interface NotifyLogMapper extends BaseMapper<NotifyLogEntity> {
}
