package cn.hongguo.tv.ui;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.test.InstrumentationTestCase;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import cn.hongguo.tv.api.Api;
import cn.hongguo.tv.cache.LibraryRepository;
import cn.hongguo.tv.cache.SeasonRepository;
import cn.hongguo.tv.cache.WatchRecord;

/** Official public seasons and actual TV detail-sheet focus, in the independent QA package. */
public class SeriesSeasonsDeviceTest extends InstrumentationTestCase {
    private MainActivity activity;
    private SeriesDialog sheet;
    private static final String FIRST="7481108346636864536",SECOND="7577339455728520217";
    private <T>T main(Supplier<T> action){AtomicReference<T> result=new AtomicReference<>();getInstrumentation().runOnMainSync(()->result.set(action.get()));return result.get();}
    private Object field(String name){try{Field field=SeriesDialog.class.getDeclaredField(name);field.setAccessible(true);return field.get(sheet);}catch(Exception error){throw new AssertionError(error);}}
    private void waitFor(String label,Supplier<Boolean> test,long timeout)throws Exception{long end=System.currentTimeMillis()+timeout;while(System.currentTimeMillis()<end){if(main(test))return;Thread.sleep(100);}fail(label);}
    private View tag(String value){return ((AlertDialog)field("dialog")).getWindow().getDecorView().findViewWithTag(value);}
    private int dp(int value){return Math.round(value*activity.getResources().getDisplayMetrics().density);}
    private boolean contains(View view,String text){if(view instanceof TextView&&((TextView)view).getText().toString().contains(text))return true;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)if(contains(group.getChildAt(i),text))return true;}return false;}
    @Override protected void setUp()throws Exception{super.setUp();QaAccountFixture.requireAnonymous(getInstrumentation().getTargetContext());}
    @Override protected void tearDown()throws Exception{main(()->{if(sheet!=null)((AlertDialog)field("dialog")).dismiss();if(activity!=null)activity.finish();return null;});super.tearDown();}

    public void testUpcomingBoardDetailStaysOpenWithoutPlayableEpisodes() throws Exception {
        Api api = new Api(getInstrumentation().getTargetContext());
        List<Api.Series> rows = api.rank("short_play", "subscribe", 1);
        if (rows.isEmpty()) rows = api.rank("ai_series", "subscribe", 1);
        assertFalse("预约榜没有可验证的作品", rows.isEmpty());
        Api.Series target = rows.get(0);
        Intent intent = new Intent(getInstrumentation().getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (MainActivity) getInstrumentation().startActivitySync(intent);
        sheet = main(() -> SeriesDialog.show(activity, target, LibraryRepository.get(activity)));
        waitFor("预约作品详情没有打开", () -> tag("detail-first") != null, 30000);
        waitFor("预约作品详情仍在加载", () -> !((TextView) field("status")).getText().toString().contains("正在加载"), 30000);
        assertFalse("无可播放剧集时播放按钮仍可点击", main(() -> tag("detail-first").isEnabled()));
        assertEquals("无可播放剧集却伪造了选集", 0, ((org.json.JSONArray) field("episodes")).length());
        assertNull("预约成功空列表不应显示加载失败重试", main(() -> tag("detail-episodes-retry")));
        assertTrue("预约成功空列表被误报为加载失败", main(() -> {
            String text = ((TextView) field("status")).getText().toString();
            return text.contains("暂无可播放") && !text.contains("加载失败");
        }));
        assertTrue("预约作品基础信息未展示", main(() -> contains((View) field("body"), target.title)));
    }

    public void testOfficialSeasonCountsAndRemoteDetailSelection()throws Exception{
        Api api=new Api(getInstrumentation().getTargetContext());SeasonRepository.Overview result=new SeasonRepository(api).overview(FIRST);
        assertEquals("found",result.status);assertEquals(2,result.items.size());assertEquals(79,result.items.get(0).series.episodeCount);assertEquals(111,result.items.get(1).series.episodeCount);assertNotNull(result.next);assertEquals(SECOND,result.next.series.seriesId);
        Intent intent=new Intent(getInstrumentation().getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity=(MainActivity)getInstrumentation().startActivitySync(intent);
        WatchRecord before=LibraryRepository.get(activity).store().find("local",SECOND);
        sheet=main(()->SeriesDialog.show(activity,result.items.get(0).series,LibraryRepository.get(activity)));
        waitFor("没有显示官方两季卡片",()->tag("detail-season:"+FIRST)!=null&&tag("detail-season:"+SECOND)!=null&&tag("detail-first").isEnabled(),120000);
        assertTrue(main(()->contains(tag("detail-season:"+FIRST),"79 集")&&contains(tag("detail-season:"+SECOND),"111 集")));
        assertTrue(main(()->tag("detail-season:"+FIRST).isSelected()));
        waitFor("紧凑详情首屏没有完整显示第一排 13 集",()->{
            View first=tag("detail-ep:1"),thirteenth=tag("detail-ep:13");
            android.widget.ScrollView viewport=(android.widget.ScrollView)((View)field("body")).getParent();
            if(first==null||thirteenth==null||!first.isShown()||!thirteenth.isShown()
                    ||first.getTop()!=thirteenth.getTop()||first.getHeight()<=0)return false;
            return first.getBottom()<=viewport.getHeight()
                    &&thirteenth.getRight()<=viewport.getWidth();
        },10000);
        assertTrue("详情头图、季卡或首排选集没有保持紧凑布局",main(()->{
            View cover=tag("detail-cover"),first=tag("detail-ep:1"),thirteenth=tag("detail-ep:13"),firstSeason=tag("detail-season:"+FIRST),secondSeason=tag("detail-season:"+SECOND);
            android.widget.ScrollView viewport=(android.widget.ScrollView)((View)field("body")).getParent();
            float density=activity.getResources().getDisplayMetrics().density;
            int coverWidth=Math.round(cover.getWidth()/density),coverHeight=Math.round(cover.getHeight()/density);
            int[] firstPos=new int[2],secondPos=new int[2];firstSeason.getLocationOnScreen(firstPos);secondSeason.getLocationOnScreen(secondPos);
            return coverWidth>=64&&coverWidth<=76&&coverHeight>=88&&coverHeight<=100
                    &&first.getTop()==thirteenth.getTop()&&first.getBottom()<=viewport.getHeight()
                    &&thirteenth.getRight()<=viewport.getWidth()
                    &&firstSeason.getHeight()<=dp(68)&&firstPos[1]==secondPos[1];
        }));
        main(()->{View resume=tag("detail-resume");(resume==null?tag("detail-first"):resume).requestFocus();return null;});
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);getInstrumentation().waitForIdleSync();
        boolean refreshFocused="detail-seasons-retry".equals(main(()->((AlertDialog)field("dialog")).getCurrentFocus().getTag()));
        if(refreshFocused){
            assertTrue(main(()->tag("detail-seasons-retry").isEnabled()));
            getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);getInstrumentation().waitForIdleSync();
        }
        assertEquals("detail-season:"+FIRST,main(()->((AlertDialog)field("dialog")).getCurrentFocus().getTag()));
        Bundle evidence=new Bundle();evidence.putString("seasonStage","two-season-cards");
        evidence.putBoolean("refreshRowTraversed",refreshFocused);evidence.putInt("verifiedSeasonCount",2);
        evidence.putInt("firstSeasonEpisodes",79);evidence.putInt("secondSeasonEpisodes",111);
        getInstrumentation().sendStatus(2,evidence);
        SeasonScreenshots.capture(getInstrumentation(),"seasons-details");
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);getInstrumentation().waitForIdleSync();
        assertEquals("detail-season:"+SECOND,main(()->((AlertDialog)field("dialog")).getCurrentFocus().getTag()));
        getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        waitFor("遥控选第二季没有更新详情和集数",()->((Api.Series)field("series")).seriesId.equals(SECOND)&&tag("detail-first").isEnabled()&&contains((View)field("body"),"111 集"),120000);
        assertTrue(main(()->tag("detail-season:"+SECOND).isSelected()));
        assertEquals(111,main(()->((org.json.JSONArray)field("episodes")).length()).intValue());
        WatchRecord after=LibraryRepository.get(activity).store().find("local",SECOND);
        if(before==null)assertNull("详情不得记录观看历史",after);
        else{assertNotNull(after);assertTrue(before.samePosition(after));assertEquals(before.watchedAt,after.watchedAt);assertEquals(before.pending,after.pending);}
        main(()->{tag("detail-season:"+FIRST).performClick();return null;});
        waitFor("反向选第一季未恢复详情",()->((Api.Series)field("series")).seriesId.equals(FIRST)&&tag("detail-first").isEnabled()&&((org.json.JSONArray)field("episodes")).length()==79,120000);
        assertTrue(main(()->tag("detail-season:"+FIRST).isSelected()));
        Bundle selected=new Bundle();selected.putString("seasonStage","remote-selection-both-directions");
        selected.putBoolean("detailSelectionSucceeded",true);selected.putBoolean("detailHistoryUnchanged",true);
        getInstrumentation().sendStatus(2,selected);
    }
}
