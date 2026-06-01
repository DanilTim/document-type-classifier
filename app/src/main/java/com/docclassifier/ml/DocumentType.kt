package com.docclassifier.ml

enum class DocumentType(
    val displayName: String,
    val emoji: String,
    val description: String,
    val keywords: List<String>
) {
    PASSPORT(
        displayName = "Паспорт РФ",
        emoji = "🪪",
        description = "Внутренний паспорт гражданина РФ",
        keywords = listOf(
            "паспорт",
            "российская федерация",
            "серия",
            "выдан",
            "код подразделения",
            "зарегистрирован",
            "дата выдачи",
            "паспорт гражданина"
        )
    ),
    ZAGRANPASSPORT(
        displayName = "Загранпаспорт",
        emoji = "✈️",
        description = "Заграничный паспорт РФ",
        keywords = listOf(
            "international",
            "passport",
            "p<rus",
            "surname",
            "given names",
            "nationality",
            "russian federation",
            "биометрический"
        )
    ),
    BIRTH_CERTIFICATE(
        displayName = "Свидетельство о рождении",
        emoji = "👶",
        description = "Свидетельство о государственной регистрации рождения",
        keywords = listOf(
            "свидетельство о рождении",
            "о рождении",
            "родился",
            "родилась",
            "родился(лась)",
            "место рождения",
            "отец",
            "мать",
            "загс",
            "актовая запись",
            "составлена запись"
        )
    ),
    SNILS(
        displayName = "СНИЛС",
        emoji = "💳",
        description = "Страховое свидетельство пенсионного страхования",
        keywords = listOf(
            "снилс",
            "страховой номер индивидуального лицевого счёта",
            "страховой номер",
            "пенсионного страхования",
            "государственного пенсионного страхования",
            "пенсионный фонд",
            "индивидуальный лицевой счёт",
            "страховое свидетельство",
            "обязательного пенсионного",
            "дата регистрации",
            "пфр"
        )
    ),
    INN(
        displayName = "ИНН",
        emoji = "📋",
        description = "Свидетельство о постановке на учёт в налоговом органе",
        keywords = listOf(
            "инн",
            "идентификационный номер налогоплательщика",
            "налогоплательщик",
            "налоговый орган",
            "федеральная налоговая",
            "свидетельство о постановке",
            "фнс"
        )
    ),
    UNKNOWN(
        displayName = "Неизвестный документ",
        emoji = "❓",
        description = "Тип документа не определён",
        keywords = emptyList()
    )
}

data class ClassificationResult(
    val documentType: DocumentType,
    val confidence: Float,
    val source: ClassificationSource
) {
    val confidencePercent: Int get() = (confidence * 100).toInt()
    val confidenceLabel: String get() = when {
        confidence >= 0.80f -> "Высокая уверенность"
        confidence >= 0.50f -> "Средняя уверенность"
        confidence >= 0.25f -> "Низкая уверенность"
        else -> "Очень низкая"
    }
}

enum class ClassificationSource {
    TFLITE_MODEL, OCR_TEXT, COMBINED
}

data class DocumentAnalysisResult(
    val top3: List<ClassificationResult>,
    val bestMatch: ClassificationResult,
    val extractedText: String = "",
    val processingTimeMs: Long = 0L,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0
) {
    val isConfident: Boolean get() = bestMatch.confidence >= 0.50f
}