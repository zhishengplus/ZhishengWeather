package com.zhisheng.weather.data

import kotlinx.serialization.json.*

/** The same measured precision/age thresholds used by the default place service. */
internal data class PreciseAddressQuality(val requested: Boolean = false, val accuracyMeters: Float? = null,
    val ageMillis: Long = Long.MAX_VALUE) {
    val street: Boolean get() = requested && accuracyMeters?.let { it.isFinite() && it > 0 && it <= 100 } == true && ageMillis in 0..120_000
    val building: Boolean get() = street && accuracyMeters!! <= 30 && ageMillis <= 60_000
}

private data class AddressPoi(val name: String, val type: String, val distance: Double)
private data class AddressAnchor(val name: String, val type: String)
private val residentialType = Regex("^(商务住宅;住宅区|商务住宅;楼宇;住宅楼|地名地址信息;普通地名;住宅区级地名)(;|$)")
private val numberedBuildingType = Regex("(门牌信息|楼栋号)")
private val workplaceType = Regex("^(公司企业;|商务住宅;产业园区|商务住宅;楼宇;(商务写字楼|工业大楼|综合楼|商住两用楼宇)|政府机构及社会团体;|科教文化服务;(学校|科研机构|档案馆)|医疗保健服务;综合医院)")
private val travelType = Regex("^(购物服务;商场;|住宿服务;|风景名胜;|体育休闲服务;(公园广场|体育场馆|影剧院);|科教文化服务;(博物馆|展览馆|美术馆|图书馆|科技馆);|交通设施服务;(机场|火车站|港口码头);)")
private val placeType = Regex("^(商务住宅|地名地址信息);")
private val transportType = Regex("(交通设施服务|道路名|公交|地铁|停车场|收费站|加油站)")
private val serviceAreaType = Regex("服务区")
private val stopType = Regex("加油站|其它能源站|充电站|停车场")
private val namedResidentialArea = Regex("(小区|住宅区|家属院)$")
private val namedWorkArea = Regex("(产业园区?|工业园区?|科技园区?|厂区|工厂|(精密|制造|工业|科技)[一二三四五六七八九十0-9]+园)$")
private fun JsonObject?.text(key: String): String = (this?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.take(120).orEmpty()
private fun JsonObject?.objectAt(key: String) = this?.get(key) as? JsonObject
private fun JsonObject?.arrayAt(key: String) = this?.get(key) as? JsonArray ?: JsonArray(emptyList())
private fun JsonObject?.number(key: String) = text(key).toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
private fun joined(vararg values: String) = values.filter(String::isNotBlank).distinct().joinToString("·")
private fun stripAdministrative(formatted: String, parts: List<String>): String {
    var suffix = formatted
    for (part in parts.filter(String::isNotBlank).distinct()) if (suffix.startsWith(part)) suffix = suffix.removePrefix(part).trim()
    return suffix
}
private fun closeDoor(street: String, number: String, distance: Double?): String =
    if (street.isNotBlank() && number.isNotBlank() && number != "0" && number.length <= 20 &&
        distance != null && distance <= 50 && !street.contains(number)) street + number else street

/** A named, unambiguous building of the containing company/compound beats its parent. */
private fun preciseAnchorName(anchor: AddressAnchor, pois: List<AddressPoi>, quality: PreciseAddressQuality): String {
    if (!quality.building || anchor.name.isBlank()) return anchor.name
    val candidates = pois.filter { it.distance <= 30 && it.name.contains(anchor.name) &&
        numberedBuildingType.containsMatchIn(it.type) && !Regex("单元|[0-9一二三四五六七八九十]+[室户]").containsMatchIn(it.name) }
    val first = candidates.firstOrNull() ?: return anchor.name
    val second = candidates.drop(1).firstOrNull { it.name != first.name }
    return if (second == null || second.distance - first.distance >= 15) first.name else anchor.name
}

/** Port of default-service buildingForRegeo: keep the containing anchor ahead of nearby shops. */
private fun addressAnchor(registered: AddressAnchor, pois: List<AddressPoi>, quality: PreciseAddressQuality,
    containingArea: AddressAnchor? = null): String? {
    if (!quality.street) return null
    val (name, type) = registered
    if (quality.building && name.isNotBlank() && (residentialType.containsMatchIn(type) || numberedBuildingType.containsMatchIn(type))) return preciseAnchorName(registered, pois, quality)
    if (name.isNotBlank() && workplaceType.containsMatchIn(type)) return preciseAnchorName(registered, pois, quality)
    if (quality.building && name.isNotBlank() && placeType.containsMatchIn(type)) return preciseAnchorName(registered, pois, quality)
    if (containingArea != null) return preciseAnchorName(containingArea, pois, quality)
    val compound = pois.firstOrNull { it.distance <= 100 && residentialType.containsMatchIn(it.type) }
    val secondCompound = pois.firstOrNull { it !== compound && residentialType.containsMatchIn(it.type) }
    val clearCompound = compound != null && (secondCompound == null || secondCompound.distance >= compound.distance * 1.5 || secondCompound.distance - compound.distance >= 60)
    val near = !quality.building && quality.accuracyMeters?.let { it.isFinite() && it <= 50 } == true
    val lot = if (compound != null && (quality.building || near && clearCompound)) pois.firstOrNull { it.distance <= 30 && numberedBuildingType.containsMatchIn(it.type) } else null
    if (compound != null && lot != null) return when {
        lot.name.contains(compound.name) -> lot.name
        compound.name.contains(lot.name) -> compound.name
        else -> joined(compound.name, lot.name)
    }
    val accuracy = quality.accuracyMeters?.toDouble() ?: 100.0
    val areaLimit = minOf(100.0, maxOf(80.0, accuracy + 50))
    val workLimit = minOf(100.0, maxOf(60.0, accuracy + 30))
    val serviceAreaLimit = minOf(200.0, maxOf(100.0, accuracy + 50))
    val anchor = pois.firstOrNull {
        residentialType.containsMatchIn(it.type) && it.distance <= areaLimit ||
            workplaceType.containsMatchIn(it.type) && it.distance <= workLimit ||
            travelType.containsMatchIn(it.type) && it.distance <= areaLimit ||
            serviceAreaType.containsMatchIn(it.type) && it.distance <= serviceAreaLimit
    }
    if (anchor != null) {
        return preciseAnchorName(AddressAnchor(anchor.name, anchor.type), pois, quality)
    }
    pois.firstOrNull { it.distance <= 30 && !transportType.containsMatchIn(it.type) }?.let { return it.name }
    pois.firstOrNull { it.distance <= 100 && (residentialType.containsMatchIn(it.type) || workplaceType.containsMatchIn(it.type) || travelType.containsMatchIn(it.type)) }?.let { return it.name }
    if (name.isNotBlank() && type.isBlank()) return name
    if (quality.building) pois.firstOrNull { it.distance <= 30 && placeType.containsMatchIn(it.type) && !transportType.containsMatchIn(it.type) }?.let { return it.name }
    return pois.firstOrNull { it.distance <= 30 && stopType.containsMatchIn(it.type) }?.name
}
private fun completeAddress(street: String, place: String?): String? {
    val label = place.orEmpty().take(120)
    return (if (label.isBlank()) street.take(120) else joined(street.take((119 - label.length).coerceAtLeast(0)), label)).ifBlank { null }
}

internal fun amapDetailedStreet(regeo: JsonObject, quality: PreciseAddressQuality): String? {
    if (!quality.street) return null
    val c = regeo.objectAt("addressComponent")
    val number = c.objectAt("streetNumber")
    val administrative = listOf(c.text("province"), c.text("city"), c.text("district"))
    val road = closeDoor(number.text("street"), number.text("number"), number.number("distance"))
    val base = joined(c.text("township"), road).takeIf { it.isNotBlank() && it !in administrative }
        ?: regeo.arrayAt("roads").mapNotNull { it as? JsonObject }.mapNotNull { r ->
            r.number("distance")?.takeIf { it <= 1000 }?.let { r.text("name").takeIf(String::isNotBlank)?.let { name -> name to it } }
        }.minByOrNull { it.second }?.first
        ?: stripAdministrative(regeo.text("formatted_address"), administrative)
    val pois = regeo.arrayAt("pois").mapNotNull { it as? JsonObject }.mapNotNull { p ->
        val name = p.text("name"); val distance = p.number("distance") ?: return@mapNotNull null
        if (name.isBlank()) null else AddressPoi(name, p.text("type"), distance)
    }.sortedBy { it.distance }
    val building = c.objectAt("building")
    fun area(row: JsonObject?): AddressAnchor? {
        val name = row.text("name").takeIf { it.isNotBlank() && it !in administrative && it != c.text("township") } ?: return null
        val type = row.text("type")
        val category = if (type.isBlank() || type.all(Char::isDigit)) {
            pois.firstOrNull { it.name == name }?.type?.takeIf(String::isNotBlank) ?: when {
                namedResidentialArea.containsMatchIn(name) -> "商务住宅;住宅区"
                namedWorkArea.containsMatchIn(name) -> "商务住宅;产业园区"
                else -> return null
            }
        } else type
        return AddressAnchor(name, category).takeIf { workplaceType.containsMatchIn(category) ||
            (quality.building && residentialType.containsMatchIn(category)) }
    }
    // Only an explicit distance of zero denotes containment. Several overlapping
    // named areas do not identify a particular company or compound.
    val containing = area(c.objectAt("neighborhood")) ?: regeo.arrayAt("aois")
        .mapNotNull { it as? JsonObject }.filter { it.number("distance") == 0.0 }
        .mapNotNull(::area).distinctBy { it.name }.singleOrNull()
    return completeAddress(base, addressAnchor(AddressAnchor(building.text("name"), building.text("type")), pois, quality, containing))
}

private fun baiduCategory(tag: String): String = when {
    tag.contains("服务区") -> "交通设施服务;道路附属设施;服务区"
    tag.contains("住宅区") -> "商务住宅;住宅区"
    tag.contains("写字楼") -> "商务住宅;楼宇;商务写字楼"
    tag.contains("公司企业") -> "公司企业;公司"
    tag.contains("产业园") || tag.contains("工业园") -> "商务住宅;产业园区"
    tag.contains("购物中心") || tag.contains("商场") -> "购物服务;商场;商场"
    tag.contains("公园") -> "体育休闲服务;公园广场;公园"
    tag.contains("旅游景点") -> "风景名胜;景点"
    tag.contains("机场") -> "交通设施服务;机场;机场"
    tag.contains("火车站") -> "交通设施服务;火车站;车站"
    tag.contains("学校") -> "科教文化服务;学校"
    tag.contains("医院") -> "医疗保健服务;综合医院"
    tag.contains("充电站") -> "交通设施服务;充电站"
    tag.contains("加油站") || tag.contains("其它能源站") -> "交通设施服务;加油站"
    tag.contains("停车") -> "交通设施服务;停车场"
    tag.contains("公交") || tag.contains("地铁") -> "交通设施服务"
    else -> tag
}

internal fun baiduDetailedStreet(result: JsonObject, quality: PreciseAddressQuality): String? {
    if (!quality.street) return null
    val c = result.objectAt("addressComponent")
    val base = joined(c.text("town"), closeDoor(c.text("street"), c.text("street_number"), c.number("distance")))
        .ifBlank {
            result.arrayAt("roads").mapNotNull { it as? JsonObject }.mapNotNull { r ->
                r.number("distance")?.takeIf { it <= 1000 }?.let { r.text("name").takeIf(String::isNotBlank)?.let { name -> name to it } }
            }.minByOrNull { it.second }?.first
                ?: stripAdministrative(result.text("formatted_address"), listOf(c.text("country"), c.text("province"), c.text("city"), c.text("district")))
        }
    val pois = result.arrayAt("pois").mapNotNull { it as? JsonObject }.mapNotNull { p ->
        val name = p.text("name"); val distance = p.number("distance") ?: return@mapNotNull null
        if (name.isBlank()) null else AddressPoi(name, baiduCategory(p.text("tag")), distance)
    }.sortedBy { it.distance }
    // A region with distance zero is a containing area, not an arbitrary nearby POI.
    val region = result.arrayAt("poiRegions").mapNotNull { it as? JsonObject }
        .firstOrNull { it.number("distance") == 0.0 && it.text("name").isNotBlank() }
    return completeAddress(base, addressAnchor(AddressAnchor(region.text("name"), baiduCategory(region.text("tag"))), pois, quality))
}
