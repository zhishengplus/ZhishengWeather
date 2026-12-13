package com.zhisheng.weather.data
import com.zhisheng.weather.model.City
import org.junit.Assert.*
import org.junit.Test
class LocatedSlotTest {
 private fun city(key:String,lat:Double=31.0)=City("测试", "", lat,121.0,key)
 @Test fun travelPreservesFavoriteAtItsOriginalLocation() {
  val manual=city("manual")
  val old=city("old").copy(isFavorite=true)
  val result=replaceLocatedCity(listOf(manual,old),"old",city("new",40.0))
  assertEquals(listOf("new","manual","old"),result.map{it.locationKey})
  assertFalse(result.first().isFavorite)
  assertEquals(old,result.first{it.locationKey=="old"})
  assertEquals(1,result.count{it.isFavorite})
 }
 @Test fun returningToSavedCityDoesNotDuplicateIt() {
  val result=replaceLocatedCity(listOf(city("old"),city("new")),"old",city("new"))
  assertEquals(1,result.size)
 }
 @Test fun firstFixDoesNotRemoveManualCities() {
  assertEquals(2,replaceLocatedCity(listOf(city("manual")),null,city("new")).size)
 }
 @Test fun reverseGeocoderFailureKeepsUsableCoordinates() {
  val c=coordinateLocation(31.23,121.47)
  assertEquals(31.23,c.latitude,0.00001)
  assertEquals(121.47,c.longitude,0.00001)
  assertEquals("当前位置",c.name)
 }
 @Test fun aRefinedSampleReplacesOnlyTheMovingSlotAndLabelsOnlyItsOwnCoordinates() {
  val first=LocationFix(31.23001,121.47001,1_800_000_000_000L,100_000_000L,null)
  val fine=first.copy(latitude=31.23009,longitude=121.47008,wallTimeMillis=first.wallTimeMillis+5_000,
   elapsedRealtimeNanos=5_100_000_000L,accuracyMeters=20f)
  val favorite=city("saved").copy(isFavorite=true)
  val initial=measuredLocationCity(first,true)
  val refined=measuredLocationCity(fine,true)
  // Rounded identity can remain the same while the real weather coordinates improve.
  val before=replaceLocatedCity(listOf(favorite),null,initial)
  val after=replaceLocatedCity(before,before.first().locationKey,refined)
  assertEquals(2,after.size)
  assertEquals(favorite,after.first{it.isFavorite})
  assertEquals(fine.latitude,after.first().latitude,0.0)
  val label=after.first().copy(name="新地区",street="测试街道")
  assertNull(updateMeasuredLabel(before.first(),label))
  assertEquals("测试街道",updateMeasuredLabel(after.first(),label)!!.street)
  assertTrue(shouldApplyLocation(before.first().locationKey,before.first().locationKey))
  assertFalse(shouldApplyLocation(before.first().locationKey,favorite.locationKey))
 }
}
