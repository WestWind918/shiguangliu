package com.eventflow.couple.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 首次启动协议门槛：未同意前不进入登录/主页。
 * 同意状态由 [UiPrefs] 保存在本机；协议实质修改时递增 LEGAL_VERSION 会再次要求同意。
 */
@Composable
fun AgreementScreen(onAgree: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
        ) {
            Spacer(Modifier.height(18.dp))
            Text(
                text = "时光流",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "在使用前，请阅读并同意下方的用户协议与隐私政策",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                LegalContent()
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onAgree,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("我已阅读并同意")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "不同意将无法使用本应用；你随时可以在「我的」页重新查看这两份文档。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** 已同意后再次查看：全屏弹窗，可滚动，顶部返回。 */
@Composable
fun LegalDocumentDialog(onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 2.dp)
                    ) {
                        TextButton(onClick = onClose) { Text("‹ 返回") }
                        Text(
                            text = "用户协议与隐私政策",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp)
                ) {
                    LegalContent()
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun LegalHeading(text: String) {
    Spacer(Modifier.height(16.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun LegalSubHeading(text: String) {
    Spacer(Modifier.height(10.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
    Spacer(Modifier.height(3.dp))
}

@Composable
private fun LegalBody(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = 21.sp
    )
}

/**
 * 协议正文（用户协议 + 隐私政策）。
 * 每次修改内容时，请同步递增 [UiPrefs.LEGAL_VERSION] 让所有用户重新阅读同意。
 */
@Composable
private fun LegalContent() {
    LegalHeading("时光流 · 用户协议")
    LegalBody("欢迎使用「时光流」。本应用是一款面向两个人的私密记录工具，用于共享时间线、纪念日、照片与悄悄话。开始使用前请仔细阅读本协议。")

    LegalSubHeading("1. 服务说明")
    LegalBody("本应用通过邮箱验证码登录，并通过邀请码将两个账号组成一个双人空间。配对成功后，该空间内的时间线、纪念日、照片与悄悄话仅你们两人可见。")

    LegalSubHeading("2. 账号与安全")
    LegalBody("请妥善保管你的邮箱与登录验证码，不要将验证码提供给他人。你的账号只可加入一个双人空间；如需更换设备或退出登录，可在「我的」页操作。因你主动泄露验证码或授权他人操作造成的风险，由你自行承担。")

    LegalSubHeading("3. 使用规范")
    LegalBody("你在使用中发布的文字、照片等内容应合法合规，不得包含违法信息、色情低俗、暴力、侮辱诽谤或侵害他人合法权益的内容；不得利用本应用骚扰、威胁他人，不得尝试越权访问其他空间的数据。违反上述规范时，我们有权在合理范围内限制或终止服务。")

    LegalSubHeading("4. 内容归属")
    LegalBody("你创建的文字、照片、纪念日与悄悄话等内容归你所有。我们仅为提供存储、同步、导出和展示服务而处理这些内容。删除、留痕与导出规则以应用内相应页面的说明为准：时间线记录、纪念日、悄悄话可由你自行编辑或删除；悄悄话在对方未拆封前可删，删除后保留留痕占位，已拆阅后不可删除。")

    LegalSubHeading("5. 服务变更与中断")
    LegalBody("我们可能因版本升级、维护或不可抗力暂停部分功能。请定期使用「导出数据」功能自行备份重要内容。因网络运营商、第三方云服务故障等导致的服务中断，我们会在合理范围内协助恢复，但不承担超出法律规定的责任。")

    LegalSubHeading("6. 未成年人")
    LegalBody("若你未满 18 周岁，请在监护人的同意与指导下使用本应用。")

    LegalHeading("时光流 · 隐私政策")
    LegalBody("我们重视你的隐私。本政策说明我们收集哪些信息、如何使用与保护，以及你享有的权利。")

    LegalSubHeading("一、我们收集的信息")
    LegalBody("1. 你的邮箱地址：用于发送登录验证码与识别账号。\n2. 你主动创建的内容：记录正文、心情、日期、照片、纪念日（含生日归属）、悄悄话正文与图片、头像、名片背景，以及你设置的「对 TA 的称呼」。\n3. 保障服务运行所必需的技术日志：如接口调用时间、错误码等，不包含你的正文与照片内容。")

    LegalSubHeading("二、我们如何使用信息")
    LegalBody("上述信息仅用于提供登录、配对、同步、照片预览、本地提醒与数据导出功能，不用于广告画像，不会向任何第三方出售或共享（法律法规另有要求的除外）。「对 TA 的称呼」仅本人可见；未到解锁时间的悄悄话正文与图片不会下发给对方设备。")

    LegalSubHeading("三、存储与保护")
    LegalBody("数据存储于腾讯云开发（CloudBase）位于中国境内的环境，用于存储服务端凭据的管理员密钥仅保存在云函数环境变量中、不随客户端分发。照片与头像存放在私有云存储桶中，通过短时有效的签名链接访问，非本空间成员无法获取。客户端与服务端之间全程使用 HTTPS 加密传输。")

    LegalSubHeading("四、权限说明")
    LegalBody("· 网络：必需，用于登录与数据同步；\n· 通知：可选，用于纪念日、生日与约定的本地提醒（由系统调度，部分机型可能延迟，关闭后不影响记录与查看）；\n· 选择照片：通过系统相册选择器完成，本应用只会收到你主动选中的那一张图片，不会读取其他照片。")

    LegalSubHeading("五、你的权利")
    LegalBody("你可以在应用内查看、编辑、删除自己的记录、纪念日与悄悄话，更换头像与名片背景，修改或清空对 TA 的称呼，导出全部数据；退出登录会清除本机缓存与照片缓存。如需进一步删除账号或全部云端数据，请联系向你提供安装包的开发者。")

    LegalSubHeading("六、未成年人信息保护")
    LegalBody("若你为未成年人，请在监护人同意与指导下使用本应用。我们不会主动收集与服务无关的个人信息。")

    LegalSubHeading("七、政策更新与联系方式")
    LegalBody("本协议与隐私政策如有实质更新，会在应用内重新展示并要求你确认。如有疑问或需要行使上述权利，请通过向你提供安装包的渠道联系开发者。")
}
