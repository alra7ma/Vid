package com.vidiohatak.linkresolver

import com.vidiohatak.domain.LinkPlatform
import com.vidiohatak.domain.PlatformCapability

object PlatformCapabilityRegistry {
    private val capabilities: Map<LinkPlatform, PlatformCapability> = mapOf(
        LinkPlatform.YOUTUBE to PlatformCapability(
            platform = LinkPlatform.YOUTUBE,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = false,
            availableQualitiesDescription = "تُعرض وتُدار الجودات رسمياً داخل تطبيق YouTube أو المتصفح؛ والروابط المباشرة المصرح بها من المالك تعرض ترويسات الجودة الفعلية.",
            knownRestrictions = "التعرف على الرابط لا يعني إمكانية تنزيله. يُحظر تجاوز DRM أو طلب كلمات مرور أو رموز مصادقة؛ يتوفر التنزيل دون اتصال عبر تطبيق YouTube الرسمي أو للروابط المباشرة المصرح بها."
        ),
        LinkPlatform.FACEBOOK to PlatformCapability(
            platform = LinkPlatform.FACEBOOK,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = false,
            availableQualitiesDescription = "يتوفر غالباً وصف الجودة العامة عند إتاحة وسائط OpenGraph في المنشورات العامة فقط.",
            knownRestrictions = "قد تتطلب المنشورات الخاصة أو المجموعات المغلقة تسجيل الدخول في تطبيق Facebook أو المتصفح؛ لا يتجاوز التطبيق قيود الخصوصية ولا يطلب ملفات جلسة."
        ),
        LinkPlatform.INSTAGRAM to PlatformCapability(
            platform = LinkPlatform.INSTAGRAM,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = false,
            availableQualitiesDescription = "تُدار جودات Reels والمنشورات داخل Instagram؛ وقد تتوفر بيانات معاينة عامة حسب إعدادات الحساب.",
            knownRestrictions = "معظم روابط Instagram محمية بسياسات المنصة وقد تطلب الفتح الرسمي داخل تطبيق Instagram أو المتصفح."
        ),
        LinkPlatform.TIKTOK to PlatformCapability(
            platform = LinkPlatform.TIKTOK,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = false,
            availableQualitiesDescription = "تتوفر بيانات المعاينة العامة (oEmbed/OG) للمقاطع العامة، وتُدار الجودات رسمياً عبر TikTok.",
            knownRestrictions = "قد تكون المقاطع مقيدة عن التنزيل المباشر وفق سياسة الناشر؛ يتوفر التشغيل الرسمي عبر التطبيق أو المتصفح."
        ),
        LinkPlatform.X_TWITTER to PlatformCapability(
            platform = LinkPlatform.X_TWITTER,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = false,
            availableQualitiesDescription = "تتوفر المعاينة العامة أو البث الرسمي عبر X، والروابط المباشرة المصرح بها على twimg تعرض مواصفات الملف.",
            knownRestrictions = "تخضع تغريدات الفيديو والبث المباشر لسياسات منصة X وتُفتح رسمياً عندما لا يكون الملف مباشراً."
        ),
        LinkPlatform.DIRECT_MEDIA to PlatformCapability(
            platform = LinkPlatform.DIRECT_MEDIA,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = true,
            availableQualitiesDescription = "الجودة الأصلية الكاملة من الخادم المباشر مع دعم الاستئناف عند توفر Accept-Ranges.",
            knownRestrictions = "يخضع الوصول لتوفر الخادم، نوع الملف المعلن، وحالة الشبكة."
        ),
        LinkPlatform.WEB_GENERIC to PlatformCapability(
            platform = LinkPlatform.WEB_GENERIC,
            canRecognizeLink = true,
            canFetchPublicMetadata = true,
            canShowThumbnail = true,
            canPlayOfficially = true,
            canDirectDownload = false,
            availableQualitiesDescription = "يُحدّد عند الفحص إذا كانت الصفحة تحتوي على وسائط مباشرة أو OpenGraph متاحة.",
            knownRestrictions = "صفحات الويب العامة قد لا تحتوي على ملف وسائط مباشر قابل للتنزيل."
        )
    )

    fun getCapability(platform: LinkPlatform): PlatformCapability =
        capabilities.getValue(platform)

    fun allCapabilities(): List<PlatformCapability> =
        LinkPlatform.entries.map { getCapability(it) }
}
