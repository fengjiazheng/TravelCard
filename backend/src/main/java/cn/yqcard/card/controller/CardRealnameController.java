package cn.yqcard.card.controller;

import cn.yqcard.card.CardStatus;
import cn.yqcard.card.dto.CardDtos.RealnameReq;
import cn.yqcard.card.dto.CardDtos.StudentVerifyReq;
import cn.yqcard.card.service.HolderService;
import cn.yqcard.card.service.StudentVerifyService;
import cn.yqcard.card.vo.CardVos.RealnameVo;
import cn.yqcard.card.vo.CardVos.StudentVerifyVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.BizException;
import cn.yqcard.framework.security.AuthContext;
import cn.yqcard.platform.sms.SmsService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 用户端：#10 实名、#11 上传学生证（持卡人 token）。入参含明文，任何日志都不要打印入参。 */
@RestController
@RequestMapping("/api/v1/cards")
public class CardRealnameController {
    private static final String SMS_SCENE_REALNAME = "realname";

    private final HolderService holderService;
    private final StudentVerifyService studentVerifyService;
    private final SmsService smsService;

    public CardRealnameController(HolderService holderService, StudentVerifyService studentVerifyService,
                                  SmsService smsService) {
        this.holderService = holderService;
        this.studentVerifyService = studentVerifyService;
        this.smsService = smsService;
    }

    /** #10 提交实名并激活。 */
    @PostMapping("/{id}/realname")
    public ApiResponse<RealnameVo> realname(@PathVariable("id") long id, @RequestBody RealnameReq req) {
        if (!Boolean.TRUE.equals(req.authAgreed()) || !Boolean.TRUE.equals(req.agreementAgreed())) {
            throw BizException.param("请先阅读并同意相关协议");
        }
        if (isBlank(req.requestId())) {
            throw BizException.param("requestId 必填");
        }
        if (isBlank(req.realName()) || isBlank(req.idCardNo()) || isBlank(req.mobile())) {
            throw BizException.param("姓名、身份证号、手机号必填");
        }
        // 传了验证码就校验（短信通道兜底）；没传视为走微信手机号组件，mock 环境不校验
        if (!isBlank(req.smsCode())) {
            smsService.verify(SMS_SCENE_REALNAME, req.mobile().trim(), req.smsCode());
        }
        var user = AuthContext.user();
        HolderService.RealnameResult result = holderService.realname(id, user.userId(), user.openid(),
                new HolderService.RealnameCmd(req.realName(), req.idCardNo(), req.mobile()));
        return ApiResponse.ok(new RealnameVo(result.status(), CardStatus.statusName(result.status()),
                result.startDate(), result.expireDate(), result.needStudentVerify()));
    }

    /** #11 上传学生证照片（1~2 张）。 */
    @PostMapping("/{id}/student-verify")
    public ApiResponse<StudentVerifyVo> studentVerify(@PathVariable("id") long id,
                                                      @RequestBody StudentVerifyReq req) {
        List<String> urls = req.imageUrls();
        if (urls == null || urls.isEmpty() || urls.size() > 2) {
            throw BizException.param("学生证照片须为 1~2 张");
        }
        var user = AuthContext.user();
        studentVerifyService.submitImages(id, user.userId(), user.openid(), urls);
        return ApiResponse.ok(new StudentVerifyVo(CardStatus.VERIFY_PENDING,
                CardStatus.VERIFYING));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
