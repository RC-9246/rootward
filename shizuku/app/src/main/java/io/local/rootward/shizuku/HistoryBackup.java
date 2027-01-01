package io.local.rootward.shizuku;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import io.github.rootleaf.ui.CareLanguage;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** A retained native document flow shared by both launchers. No storage permission is requested. */
public final class HistoryBackup extends Fragment {
  public interface Listener { void onHistoryRestored(); }
  private static final String TAG = "history-transfer";
  private static final int MENU=0, SAVE=1, OPEN=2, PREVIEW=3, MODE=4, CONFIRM=5, BUSY=6, DONE=7, RESTORE=8;
  private static final Executor IO = Executors.newSingleThreadExecutor();
  private int step;
  private String message;
  private Uri document;
  private AlertDialog dialog;
  private boolean separate, ended, refreshed, hiddenWhileBusy;
  private HistoryBackupFormat.Summary approved;

  public static void show(Activity activity) {
    if (activity.isDestroyed() || activity.isFinishing()) return;
    android.app.FragmentManager fm = activity.getFragmentManager();
    Fragment active = fm.findFragmentByTag(TAG);
    if (active instanceof HistoryBackup) {
      HistoryBackup flow = (HistoryBackup) active;
      flow.hiddenWhileBusy = false;
      flow.render();
      return;
    }
    fm.beginTransaction().add(new HistoryBackup(),TAG).commit();
    fm.executePendingTransactions();
  }

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    setRetainInstance(true);
    if (state != null) {
      int before = state.getInt("step");
      if (before == SAVE || before == OPEN) step=before;
      else {
        step=DONE;
        message=t("操作中断，请核对记录后再试。","Transfer interrupted. Check your history before retrying.");
      }
    }
  }
  @Override public void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    out.putInt("step",step);
  }
  @Override public void onResume() { super.onResume(); render(); }
  @Override public void onPause() {
    dismiss();
    super.onPause();
  }
  @Override public void onDestroy() { ended = true; dismiss(); super.onDestroy(); }
  private void dismiss() {
    if (dialog != null) dialog.dismiss();
    dialog = null;
  }
  private String t(String zh,String en) { return CareLanguage.text(getActivity(),zh,en); }
  private void close() {
    if (ended) return;
    ended=true;
    dismiss();
    if (isAdded()) getFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
  }
  private void move(int next) { step=next; render(); }

  private void render() {
    if (!isResumed() || ended) return;
    dismiss();
    if (step==SAVE || step==OPEN || (step==BUSY && hiddenWhileBusy)) return;
    if (refreshed) {
      refreshed=false;
      if (getActivity() instanceof Listener) ((Listener)getActivity()).onHistoryRestored();
    }
    AlertDialog.Builder b = new AlertDialog.Builder(getActivity())
        .setTitle(t("历史备份与恢复","History transfer"))
        .setOnCancelListener(d -> close())
        .setNegativeButton(t("取消","Cancel"),(d,i) -> close());
    switch (step) {
      case MENU:
        b.setItems(new String[]{t("导出历史备份","Export history backup"),
                t("预检备份或 CSV","Check a backup or CSV")},
            (d,i) -> { if (i==0) explain(); else pick(OPEN); });
        break;
      case BUSY:
        b.setMessage(t("正在处理本机记录。关闭提示后操作仍将继续。","Processing history. Closing this notice will not stop the operation."))
            .setOnCancelListener(d -> hiddenWhileBusy=true)
            .setNegativeButton(t("隐藏","Hide"),(d,i) -> hiddenWhileBusy=true);
        break;
      case PREVIEW:
        b.setTitle(t("备份已通过校验","Backup checked"))
            .setMessage(summary(approved) + t("\n\n仅恢复到空白历史库。不会恢复控制设置、授权、设备身份或事件。请仅使用自己信任的文件。",
                "\n\nRequires empty history. Settings, permissions, device identity and events stay on this device. Only continue with a trusted file."))
            .setPositiveButton(t("继续","Continue"),(d,i) -> move(MODE));
        break;
      case MODE:
        b.setTitle(t("这是原来的电池吗？","Is this the same battery?"))
            .setItems(new String[]{t("换机或换电，分开统计","New device or battery · separate history"),
                t("同一块电池，延续统计","Same battery · continue history")},
                (d,i) -> { separate=i==0; move(CONFIRM); });
        break;
      case CONFIRM:
        b.setTitle(t("确认恢复历史","Restore history?"))
            .setMessage(summary(approved) + "\n\n" + (separate
                ? t("旧记录归档，当前电池从现在开始统计。","Keep older battery groups. Start a new group now.")
                : t("把备份中的最后一组作为当前电池，纳入健康与速度估算。不同电池请返回选择分开统计。",
                    "Use the last group for this battery’s health and charging estimates. Choose this only for the same battery.")))
            .setPositiveButton(t("恢复","Restore"),(d,i) -> run(RESTORE));
        break;
      default:
        b.setMessage(message).setNegativeButton(t("完成","Done"),(d,i) -> close());
    }
    dialog=b.show();
  }

  private void explain() {
    dismiss();
    dialog=new AlertDialog.Builder(getActivity()).setTitle(t("导出历史备份","Export history backup"))
        .setMessage(t("文件包含采样时间、电量、温度、充电数据、配件名称及换电分组。文件未加密，请保存到可信位置。未结束的充电片段仅保留样本。",
            "Includes sample times, readings, accessory labels and battery groups. Keep this unencrypted file in a trusted location. Open sessions retain samples only."))
        .setNegativeButton(t("取消","Cancel"),(d,i) -> close()).setOnCancelListener(d -> close())
        .setPositiveButton(t("选择位置","Choose location"),(d,i) -> pick(SAVE)).show();
  }
  private void pick(int action) {
    Intent i=new Intent(action==SAVE ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE).setType(action==SAVE ? "application/octet-stream" : "*/*");
    if (action==SAVE) i.putExtra(Intent.EXTRA_TITLE, "Rootward-history.rwh");
    step=action;
    try { startActivityForResult(i,action); }
    catch (RuntimeException e) {
      message=t("无法打开系统文件选择器。","The system file picker is unavailable.");
      move(DONE);
    }
  }

  @Override public void onActivityResult(int request, int result, Intent data) {
    if ((request!=SAVE && request!=OPEN) || request!=step || ended) return;
    if (result!=Activity.RESULT_OK) { close(); return; }
    document=data==null ? null : data.getData();
    if (document==null || !"content".equals(document.getScheme())) {
      message=t("请选择系统文件提供方的文档。","Choose a document from the system picker.");
      move(DONE);
      return;
    }
    run(request);
  }

  private String summary(HistoryBackupFormat.Summary s) {
    return t("采样","Samples")+"  "+s.samples+"\n"+t("电池分组","Battery groups")+"  "+s.groups
        +"\n"+t("容量记录","Capacity records")+"  "+s.capacities+"\n"+t("配件标记","Accessory labels")+"  "+s.labels;
  }

  private void run(int action) {
    Context app=getActivity().getApplicationContext();
    Uri uri=document;
    byte[] checksum=approved==null ? null : approved.digest;
    boolean newBattery=separate;
    move(BUSY);
    IO.execute(() -> {
      HistoryBackupFormat.Summary info=null;
      int code=0;
      try (Archive archive=new Archive(app)) {
        if (action==OPEN) {
          try (InputStream src=app.getContentResolver().openInputStream(uri)) {
            if (src==null) throw new IOException();
            info=HistoryBackupFormat.read(src,null);
          }
          if (!info.csv && !info.empty() && !HistoryBackupStore.vacant(archive.getReadableDatabase())) code=1;
        } else info=transfer(app,archive,uri,action,checksum,newBattery);
      } catch (HistoryBackupStore.Occupied e) { code=1; }
      catch (HistoryBackupFormat.TooLarge e) { code=2; }
      catch (IOException | RuntimeException e) { code=3; }
      final int outcome=code;
      final HistoryBackupFormat.Summary value=info;
      new Handler(Looper.getMainLooper()).post(() -> complete(app,action,outcome,value));
    });
  }

  private void complete(Context app,int action,int error,HistoryBackupFormat.Summary s) {
    if (ended) return;
    hiddenWhileBusy=false;
    boolean en=CareLanguage.english(app);
    String note;
    if (error==1) note=en ? "History already exists. Nothing was overwritten. Restore only before the first recording on a new installation."
        : "已有历史，未覆盖任何记录。只可在新安装且尚未开始记录时恢复。";
    else if (error==2) note=en ? "Limit exceeded. Use at most 24 MiB, 200,000 samples, 50,000 estimates and 4,096 battery groups."
        : "超过上限。文件最大 24 MiB、20 万条样本、5 万条容量记录和 4096 组电池。";
    else if (error!=0) note=action==SAVE
        ? (en ? "Export failed. Discard the incomplete file and check free space." : "导出失败，请删除不完整文件并检查剩余空间。")
        : (en ? "Cannot read or verify this file. Check its format, version and access, then retry. No history was imported."
          : "无法读取或校验文件，请检查格式、版本及读取权限。未导入历史。");
    else if (action==RESTORE) {
      refreshed=true;
      note=en ? "History restored. No charging controls were changed." : "历史已恢复，充电控制未更改。";
    } else if (s.csv) note=en ? "CSV structure checked. CSV lacks reliable battery boundaries and is read-only. Use an .rwh backup for recovery."
        : "CSV 结构已核对，缺少可靠的换电边界，仅供预检。恢复请选 .rwh 备份。";
    else if (s.empty()) note=en ? "No saved history to transfer." : "暂无已保存的历史记录。";
    else if (action==SAVE) note=en ? "History backup exported. Keep this file private." : "历史备份已导出，请妥善保管。";
    else { approved=s; move(PREVIEW); return; }
    message=note+(s==null ? "" : "\n\n"+(en ? "Samples  " : "采样  ")+s.samples
        +"\n"+(en ? "Capacity records  " : "容量记录  ")+s.capacities);
    move(DONE);
  }

  private static HistoryBackupFormat.Summary transfer(Context app, Archive archive, Uri uri,
      int action, byte[] approved, boolean separate) throws IOException {
    // Unlink the private staging file immediately. Closing its descriptors also clears it after a crash.
    File stage=File.createTempFile("history-", ".tmp",app.getCacheDir());
    try (FileOutputStream out=new FileOutputStream(stage); FileInputStream in=new FileInputStream(stage)) {
      if (!stage.delete()) throw new IOException();
      if (action==SAVE) {
        HistoryBackupStore.exportTo(archive.getWritableDatabase(),out);
        HistoryBackupFormat.Summary s=HistoryBackupFormat.read(in,null);
        in.getChannel().position(0);
        try (OutputStream target=app.getContentResolver().openOutputStream(uri,"wt")) {
          if (target==null) throw new IOException();
          copy(in,target);
        }
        return s;
      }
      try (InputStream src=app.getContentResolver().openInputStream(uri)) {
        if (src==null) throw new IOException();
        copy(src,out);
      }
      HistoryBackupStore.restore(archive.getWritableDatabase(),in,approved,separate,System.currentTimeMillis());
      return null;
    } finally { stage.delete(); }
  }

  private static void copy(InputStream in,OutputStream out) throws IOException {
    byte[] buffer=new byte[32768];
    int total=0;
    for (int n; (n=in.read(buffer))!=-1;) {
      if (n==0) throw new IOException();
      if ((total+=n)>HistoryBackupFormat.MAX_BYTES) throw new HistoryBackupFormat.TooLarge();
      out.write(buffer,0,n);
    }
    out.flush();
  }
}
