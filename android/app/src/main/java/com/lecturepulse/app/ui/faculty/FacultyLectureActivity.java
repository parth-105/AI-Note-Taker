package com.lecturepulse.app.ui.faculty;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.tabs.TabLayoutMediator;
import com.lecturepulse.app.LecturePulseApp;
import com.lecturepulse.app.R;
import com.lecturepulse.app.core.Resource;
import com.lecturepulse.app.core.TimeFormatter;
import com.lecturepulse.app.data.model.LectureModels;
import com.lecturepulse.app.data.socket.SocketManager;
import com.lecturepulse.app.databinding.ActivityLectureWorkspaceBinding;
import com.lecturepulse.app.ui.common.WindowInsetsHelper;
import com.lecturepulse.app.ui.shared.MaterialsFragment;

public class FacultyLectureActivity extends AppCompatActivity implements SocketManager.LectureEventListener {

    private static final String EXTRA_ID = "lecture_id";
    private static final String EXTRA_TITLE = "lecture_title";
    private static final String EXTRA_TOPIC = "lecture_topic";

    private ActivityLectureWorkspaceBinding binding;
    private LecturePulseApp app;
    private String lectureId;
    private LectureModels.LectureDto lecture;
    private final Handler timerHandler = new Handler(Looper.getMainLooper());

    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (lecture != null && lecture.isActive() && lecture.startTime != null) {
                binding.tvTimer.setText(TimeFormatter.formatElapsed(
                        TimeFormatter.elapsedSecondsSince(lecture.startTime, System.currentTimeMillis())));
            }
            timerHandler.postDelayed(this, 1000L);
        }
    };

    public static Intent createIntent(@NonNull Context context,
                                      @NonNull String lectureId,
                                      @Nullable String title,
                                      @Nullable String topic) {
        Intent i = new Intent(context, FacultyLectureActivity.class);
        i.putExtra(EXTRA_ID, lectureId);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_TOPIC, topic);
        return i;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLectureWorkspaceBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        WindowInsetsHelper.applySystemBars(binding.topBar, true, false);
        WindowInsetsHelper.applySystemBars(binding.viewPager, false, true);

        app = LecturePulseApp.from(this);
        lectureId = getIntent().getStringExtra(EXTRA_ID);
        if (lectureId == null || lectureId.isEmpty()) {
            finish();
            return;
        }

        binding.btnBack.setOnClickListener(v -> finish());
        binding.tvLectureTitle.setText(orDef(getIntent().getStringExtra(EXTRA_TITLE), "Command Center"));
        binding.tvTopicChip.setText(orDef(getIntent().getStringExtra(EXTRA_TOPIC), "Owner View"));

        binding.viewPager.setAdapter(new FragmentStateAdapter(this) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                switch (position) {
                    case 0: return FacultyOverviewFragment.newInstance(lectureId);
                    case 1: return FacultyClustersFragment.newInstance(lectureId);
                    case 2: return MaterialsFragment.newInstance(lectureId, true);
                    case 3: return FacultyNotesAiFragment.newInstance(lectureId);
                    default: return FacultyParticipantsFragment.newInstance(lectureId);
                }
            }

            @Override
            public int getItemCount() {
                return 5;
            }
        });

        String[] titles = new String[]{
                getString(R.string.tab_overview),
                getString(R.string.tab_clusters),
                getString(R.string.tab_materials),
                getString(R.string.tab_notes),
                getString(R.string.tab_roster)
        };
        int[] icons = new int[]{
                R.drawable.ic_insights,
                R.drawable.ic_layers,
                R.drawable.ic_slides,
                R.drawable.ic_auto_awesome,
                R.drawable.ic_group
        };
        new TabLayoutMediator(binding.tabLayout, binding.viewPager, (tab, pos) -> {
            tab.setText(titles[pos]);
            tab.setIcon(icons[pos]);
        }).attach();

        binding.btnHeaderQr.setVisibility(View.VISIBLE);
        binding.btnHeaderQr.setOnClickListener(v -> {
            String title = lecture != null ? lecture.title : getIntent().getStringExtra(EXTRA_TITLE);
            String code = lecture != null ? lecture.sessionCode : null;
            startActivity(ProjectorCodeActivity.createIntent(this, title, code));
        });

        app.getSocketManager().getConnectionState().observe(this, this::renderSocketState);
        app.getSocketManager().addListener(this);
        // Faculty joins room with heartbeat=false (verified server-side not to inflate studentCount)
        app.getSocketManager().joinLecture(lectureId, false, null);

        refreshLecture();
    }

    private void refreshLecture() {
        app.getLectureRepository().getLecture(lectureId).observe(this, res -> {
            if (res.status == Resource.Status.SUCCESS && res.data != null) {
                lecture = res.data;
                binding.tvLectureTitle.setText(orDef(lecture.title, "Lecture"));
                binding.tvTopicChip.setText(lecture.sessionCode != null ? lecture.sessionCode : orDef(lecture.topic, ""));
                binding.endedBanner.setVisibility(lecture.isEnded() ? View.VISIBLE : View.GONE);
            }
        });
    }

    private void renderSocketState(@NonNull SocketManager.ConnectionState state) {
        int fgAttr, bgAttr, textRes;
        boolean pulse;
        switch (state) {
            case CONNECTED:
                fgAttr = R.attr.cliColorLive; bgAttr = R.attr.cliColorLiveContainer;
                textRes = R.string.socket_live; pulse = true; break;
            case RECONNECTING:
                fgAttr = R.attr.cliColorImportant; bgAttr = R.attr.cliColorImportantContainer;
                textRes = R.string.socket_reconnecting; pulse = true; break;
            case CONNECTING:
                fgAttr = R.attr.cliColorQuestion; bgAttr = R.attr.cliColorQuestionContainer;
                textRes = R.string.socket_connecting; pulse = true; break;
            default:
                fgAttr = R.attr.cliColorConfusion; bgAttr = R.attr.cliColorConfusionContainer;
                textRes = R.string.socket_offline; pulse = false; break;
        }
        int fg = MaterialColors.getColor(binding.pillSocket, fgAttr);
        int bg = MaterialColors.getColor(binding.pillSocket, bgAttr);
        binding.tvSocketStatus.setText(textRes);
        binding.tvSocketStatus.setTextColor(fg);
        binding.pillSocket.setBackgroundTintList(ColorStateList.valueOf(bg));
        binding.dotSocket.setDotColor(fg);
        binding.dotSocket.setPulsing(pulse);
    }

    @Override
    public void onLectureStarted(@NonNull String id) {
        if (lectureId.equals(id)) refreshLecture();
    }

    @Override
    public void onLectureEnded(@NonNull String id) {
        if (lectureId.equals(id)) refreshLecture();
    }

    @Override
    protected void onResume() {
        super.onResume();
        timerHandler.post(timerTick);
    }

    @Override
    protected void onPause() {
        timerHandler.removeCallbacks(timerTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        app.getSocketManager().removeListener(this);
        app.getSocketManager().leaveLecture(lectureId);
        super.onDestroy();
    }

    private static String orDef(@Nullable String s, String def) {
        return s == null || s.trim().isEmpty() ? def : s.trim();
    }
}
