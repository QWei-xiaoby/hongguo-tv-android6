package cn.hongguo.tv.ui;

import android.os.Bundle;
import java.io.IOException;
import org.json.JSONObject;
import cn.hongguo.tv.account.Account;

/** Feed the real episode worker a deterministic error without starting any transport. */
public final class SeasonPlayerFixtureActivity extends PlayerActivity {
    @Override protected void onCreate(Bundle saved) {
        if (!getPackageName().endsWith(".qa")) throw new IllegalStateException("只允许独立 QA 测试包");
        if (Account.load(this).loggedIn()) throw new IllegalStateException("离线 QA 请使用未登录的独立测试包");
        super.onCreate(saved);
    }

    @Override protected JSONObject episodeVideoModel(String vid) throws IOException {
        throw new IOException("受控离线");
    }
}
