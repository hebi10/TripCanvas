package com.hebi.tripcanvas.wallpaper

import java.text.Normalizer
import java.util.Locale

internal enum class WallpaperLanguage(val label: String) {
    ENGLISH("영어"),
    JAPANESE("일본어"),
    CHINESE_SIMPLIFIED("중국어 간체"),
}

internal data class WallpaperPhrase(val id: String, val text: String, val meaning: String)

internal object WallpaperPhrases {
    private val whitespace = Regex("[\\p{Z}\\s]+")
    private val english = listOf(
        WallpaperPhrase("en-station", "Excuse me, where is the train station?", "실례합니다, 기차역이 어디인가요?"),
        WallpaperPhrase("en-restroom", "Where is the restroom?", "화장실이 어디인가요?"),
        WallpaperPhrase("en-map", "Could you show me on the map?", "지도에서 알려주실 수 있나요?"),
        WallpaperPhrase("en-order", "I'd like this, please.", "이걸로 주세요."),
        WallpaperPhrase("en-bill", "Could I get the bill, please?", "계산서 부탁드립니다."),
        WallpaperPhrase("en-card", "Can I pay by card?", "카드로 결제할 수 있나요?"),
        WallpaperPhrase("en-help", "Could you help me, please?", "도와주실 수 있나요?"),
        WallpaperPhrase("en-slowly", "Could you speak more slowly, please?", "조금 더 천천히 말씀해 주실 수 있나요?"),
    )
    private val japanese = listOf(
        WallpaperPhrase("ja-station", "すみません、駅はどこですか？", "실례합니다, 역이 어디인가요?"),
        WallpaperPhrase("ja-restroom", "トイレはどこですか？", "화장실이 어디인가요?"),
        WallpaperPhrase("ja-map", "地図で教えていただけますか？", "지도에서 알려주실 수 있나요?"),
        WallpaperPhrase("ja-order", "これをお願いします。", "이걸로 주세요."),
        WallpaperPhrase("ja-bill", "お会計をお願いします。", "계산 부탁드립니다."),
        WallpaperPhrase("ja-card", "カードで払えますか？", "카드로 결제할 수 있나요?"),
        WallpaperPhrase("ja-help", "手伝っていただけますか？", "도와주실 수 있나요?"),
        WallpaperPhrase("ja-slowly", "もう少しゆっくり話していただけますか？", "조금 더 천천히 말씀해 주실 수 있나요?"),
    )
    private val chinese = listOf(
        WallpaperPhrase("zh-hans-station", "请问，火车站在哪里？", "실례합니다, 기차역이 어디인가요?"),
        WallpaperPhrase("zh-hans-restroom", "洗手间在哪里？", "화장실이 어디인가요?"),
        WallpaperPhrase("zh-hans-map", "您能在地图上指给我看吗？", "지도에서 알려주실 수 있나요?"),
        WallpaperPhrase("zh-hans-order", "请给我这个。", "이걸로 주세요."),
        WallpaperPhrase("zh-hans-bill", "麻烦买单。", "계산 부탁드립니다."),
        WallpaperPhrase("zh-hans-card", "可以刷卡吗？", "카드로 결제할 수 있나요?"),
        WallpaperPhrase("zh-hans-help", "您能帮我一下吗？", "도와주실 수 있나요?"),
        WallpaperPhrase("zh-hans-slowly", "您能说慢一点吗？", "조금 더 천천히 말씀해 주실 수 있나요?"),
    )

    fun suggest(country: String, city: String): WallpaperLanguage? {
        val countryName = normalize(country)
        val cityName = normalize(city)
        val cityDestination = Destination.entries.firstOrNull { cityName in it.cityAliases }
        if (countryName.isEmpty()) return cityDestination?.language

        val countryDestination = Destination.entries.firstOrNull { countryName in it.countryAliases }
        if (cityDestination != null && cityDestination != countryDestination) return null
        return countryDestination?.language
    }

    fun forLanguage(language: WallpaperLanguage): List<WallpaperPhrase> = when (language) {
        WallpaperLanguage.ENGLISH -> english
        WallpaperLanguage.JAPANESE -> japanese
        WallpaperLanguage.CHINESE_SIMPLIFIED -> chinese
    }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .replace(whitespace, " ")
        .trim()
        .lowercase(Locale.ROOT)

    private enum class Destination(
        val language: WallpaperLanguage?,
        val countryAliases: Set<String>,
        val cityAliases: Set<String>,
    ) {
        JAPAN(
            WallpaperLanguage.JAPANESE,
            setOf("japan", "jp", "jpn", "일본", "日本"),
            setOf(
                "tokyo", "도쿄", "동경", "東京", "osaka", "오사카", "大阪", "kyoto", "교토", "京都",
                "fukuoka", "후쿠오카", "福岡", "sapporo", "삿포로", "札幌", "yokohama", "요코하마", "横浜",
                "naha", "나하", "那覇", "nagoya", "나고야", "名古屋", "okinawa", "오키나와", "沖縄",
            ),
        ),
        CHINA(
            WallpaperLanguage.CHINESE_SIMPLIFIED,
            setOf("china", "mainland china", "cn", "chn", "prc", "중국", "중국 본토", "中国", "中國", "中华人民共和国"),
            setOf(
                "beijing", "베이징", "북경", "北京", "shanghai", "상하이", "上海", "guangzhou", "광저우", "广州", "廣州",
                "shenzhen", "선전", "深圳", "chengdu", "청두", "成都", "qingdao", "칭다오", "青岛", "青島",
            ),
        ),
        UNITED_STATES(
            WallpaperLanguage.ENGLISH,
            setOf("us", "u.s.", "usa", "u.s.a.", "united states", "united states of america", "미국"),
            setOf(
                "new york", "new york city", "nyc", "뉴욕", "los angeles", "로스앤젤레스",
                "san francisco", "샌프란시스코", "seattle", "시애틀",
            ),
        ),
        UNITED_KINGDOM(
            WallpaperLanguage.ENGLISH,
            setOf(
                "uk", "u.k.", "gb", "gbr", "united kingdom", "great britain", "영국", "england", "잉글랜드",
                "scotland", "스코틀랜드", "wales", "웨일스", "northern ireland", "북아일랜드",
            ),
            setOf("london", "런던", "edinburgh", "에든버러", "cardiff", "카디프", "belfast", "벨파스트"),
        ),
        AUSTRALIA(
            WallpaperLanguage.ENGLISH,
            setOf("australia", "au", "aus", "호주", "오스트레일리아"),
            setOf("sydney", "시드니", "melbourne", "멜버른", "brisbane", "브리즈번", "canberra", "캔버라"),
        ),
        NEW_ZEALAND(
            WallpaperLanguage.ENGLISH,
            setOf("new zealand", "nz", "nzl", "뉴질랜드"),
            setOf("auckland", "오클랜드", "wellington", "웰링턴", "christchurch", "크라이스트처치"),
        ),
        IRELAND(
            WallpaperLanguage.ENGLISH,
            setOf("ireland", "republic of ireland", "ie", "irl", "아일랜드"),
            setOf("dublin", "더블린"),
        ),
        NO_SUPPORTED_DEFAULT(
            null,
            emptySet(),
            setOf("hong kong", "홍콩", "香港", "macau", "macao", "마카오", "澳门", "澳門", "taipei", "타이베이", "台北", "臺北"),
        ),
    }
}
