package com.qtzero.attendance.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.qtzero.attendance.AppContainer;
import com.qtzero.attendance.AttendanceApp;
import com.qtzero.attendance.R;
import com.qtzero.attendance.ble.GattProtocol;
import com.qtzero.attendance.ble.MockBleClient;
import com.qtzero.attendance.data.Repository;
import com.qtzero.attendance.data.model.AttendanceRecord;
import com.qtzero.attendance.data.model.AttendanceSession;
import com.qtzero.attendance.domain.AttendanceService;
import com.qtzero.attendance.domain.CheckInResult;
import com.qtzero.attendance.domain.Status;
import com.qtzero.attendance.domain.TimeProvider;
import com.qtzero.attendance.domain.TokenManager;
import com.qtzero.attendance.util.AppConfig;
import com.qtzero.attendance.util.PermissionUtil;
import com.qtzero.attendance.web.NetworkAddressProvider;

import java.util.List;
import java.util.UUID;

public final class SettingsFragment extends Fragment {
    private static final int REQ_BLE_PERMISSION = 3001;

    private AppContainer container;
    private Repository repository;
    private AttendanceService service;

    private TextView tvBlePermissionStatus;
    private TextView tvNetworkStatus;
    private TextView tvServiceUuid;
    private TextView tvVersionInfo;
    private EditText etPort;
    private EditText etBleTimeout;
    private MaterialButton btnMockCheckIn;
    private MaterialButton btnMockBleCheckIn;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        this.container = ((AttendanceApp) requireActivity().getApplication()).getContainer();
        this.repository = container.getRepository();
        this.service = container.getAttendanceService();

        tvBlePermissionStatus = view.findViewById(R.id.tvBlePermissionStatus);
        tvNetworkStatus = view.findViewById(R.id.tvNetworkStatus);
        tvServiceUuid = view.findViewById(R.id.tvServiceUuid);
        tvVersionInfo = view.findViewById(R.id.tvVersionInfo);
        etPort = view.findViewById(R.id.etPort);
        etBleTimeout = view.findViewById(R.id.etBleTimeout);
        btnMockCheckIn = view.findViewById(R.id.btnMockCheckIn);
        btnMockBleCheckIn = view.findViewById(R.id.btnMockBleCheckIn);

        tvServiceUuid.setText("Service: " + AppConfig.SERVICE_UUID
                + "\nSESSION: " + AppConfig.CHARACTERISTIC_SESSION_UUID
                + "\nCHECKIN: " + AppConfig.CHARACTERISTIC_CHECKIN_UUID
                + "\nRESULT: " + AppConfig.CHARACTERISTIC_RESULT_UUID);
        tvVersionInfo.setText("版本 3.0.0 · 阶段：传统考勤 + 路线 A 蓝牙 GATT + 路线 B 局域网 Web\n"
                + "路线 A 的广播、GATT 服务与帧协议已实现；真机 BLE 外设模式与笔记本 Web Bluetooth 仍需实测。");

        etPort.setText(String.valueOf(container.getHttpPort()));
        etBleTimeout.setText(String.valueOf(container.getBleTimeoutSec()));

        view.findViewById(R.id.btnRequestBlePermission).setOnClickListener(v -> {
            if (!PermissionUtil.hasBlePermissions(requireContext()) && PermissionUtil.requiredBlePermissions().length > 0) {
                PermissionUtil.requestBlePermissions(requireActivity(), REQ_BLE_PERMISSION);
            } else {
                Toast.makeText(requireContext(), "当前系统无需额外申请蓝牙权限", Toast.LENGTH_SHORT).show();
                updatePermissionStatus();
            }
        });
        view.findViewById(R.id.btnRefreshNetwork).setOnClickListener(v -> refreshNetwork());
        view.findViewById(R.id.btnCopyUuid).setOnClickListener(v -> copyUuid());
        view.findViewById(R.id.btnSavePort).setOnClickListener(v -> savePort());
        view.findViewById(R.id.btnSaveTimeout).setOnClickListener(v -> saveBleTimeout());
        view.findViewById(R.id.btnDemoSetup).setOnClickListener(v -> createDemoSetup());
        btnMockCheckIn.setOnClickListener(v -> mockCheckIn());
        btnMockBleCheckIn.setOnClickListener(v -> mockBleCheckIn());
    }

    @Override
    public void onResume() {
        super.onResume();
        updatePermissionStatus();
        refreshNetwork();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BLE_PERMISSION) {
            updatePermissionStatus();
        }
    }

    private void updatePermissionStatus() {
        if (tvBlePermissionStatus != null) {
            tvBlePermissionStatus.setText(PermissionUtil.statusText(requireContext()));
        }
    }

    private void refreshNetwork() {
        if (tvNetworkStatus == null) {
            return;
        }
        tvNetworkStatus.setText("正在检测局域网 IPv4 地址…");
        container.runTask(NetworkAddressProvider::getLanIpv4Addresses,
                new AppContainer.TaskCallback<List<String>>() {
                    @Override
                    public void onSuccess(List<String> value) {
                        if (getView() == null || tvNetworkStatus == null) {
                            return;
                        }
                        if (value == null || value.isEmpty()) {
                            tvNetworkStatus.setText("未检测到局域网 IPv4 地址。请连接 Wi-Fi/热点；模拟器可用 adb forward 验证 HTTP。");
                        } else {
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < value.size(); i++) {
                                if (i > 0) {
                                    sb.append(" / ");
                                }
                                sb.append(value.get(i));
                            }
                            tvNetworkStatus.setText(sb.toString());
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() != null && tvNetworkStatus != null) {
                            tvNetworkStatus.setText("检测网络地址失败");
                        }
                    }
                });
    }

    private void copyUuid() {
        ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Service UUID", AppConfig.SERVICE_UUID));
            Toast.makeText(requireContext(), "Service UUID 已复制", Toast.LENGTH_SHORT).show();
        }
    }

    private void savePort() {
        int port;
        try {
            port = Integer.parseInt(etPort.getText().toString().trim());
        } catch (NumberFormatException e) {
            Toast.makeText(requireContext(), "端口必须为数字", Toast.LENGTH_SHORT).show();
            return;
        }
        if (port < AppConfig.MIN_HTTP_PORT || port > AppConfig.MAX_HTTP_PORT) {
            Toast.makeText(requireContext(), "端口需在 1024～65535 之间", Toast.LENGTH_SHORT).show();
            return;
        }
        container.setHttpPort(port);
        String suffix = container.getCoordinator().isWebRunning() ? "；下次开启 Web 时生效" : "";
        Toast.makeText(requireContext(), "HTTP 端口已保存为 " + port + suffix, Toast.LENGTH_SHORT).show();
    }

    private void saveBleTimeout() {
        int seconds;
        try {
            seconds = Integer.parseInt(etBleTimeout.getText().toString().trim());
        } catch (NumberFormatException e) {
            Toast.makeText(requireContext(), "超时时间必须为数字", Toast.LENGTH_SHORT).show();
            return;
        }
        if (seconds < AppConfig.MIN_BLE_TIMEOUT_SEC || seconds > AppConfig.MAX_BLE_TIMEOUT_SEC) {
            Toast.makeText(requireContext(), "蓝牙超时需在 5～120 秒之间", Toast.LENGTH_SHORT).show();
            return;
        }
        container.setBleTimeoutSec(seconds);
        Toast.makeText(requireContext(), "蓝牙超时已保存为 " + seconds + " 秒（路线 A 分片重组超时，重启应用后生效）",
                Toast.LENGTH_SHORT).show();
    }

    private void createDemoSetup() {
        container.runTask(() -> repository.createDemoSetup(),
                new AppContainer.TaskCallback<Long>() {
                    @Override
                    public void onSuccess(Long value) {
                        if (getView() != null) {
                            Toast.makeText(requireContext(),
                                    "演示课程与 10 名学生已就绪（课程 #" + value + "）",
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onError(Throwable error) {
                        if (getView() != null) {
                            Toast.makeText(requireContext(), "生成失败：" + message(error), Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    private void mockCheckIn() {
        btnMockCheckIn.setEnabled(false);
        container.runTask(() -> {
            AttendanceSession ongoing = service.getOngoingSession();
            if (ongoing == null) {
                return "当前没有进行中的场次，请先在「考勤」页创建场次";
            }
            List<AttendanceRecord> records = service.listRecords(ongoing.id);
            AttendanceRecord target = null;
            for (AttendanceRecord r : records) {
                if (r.status == Status.ABSENT && !r.manualLock && r.source == com.qtzero.attendance.domain.Source.NONE) {
                    target = r;
                    break;
                }
            }
            if (target == null) {
                return "当前场次没有可模拟签到的未到学生";
            }
            CheckInResult result = service.mockAutoCheckIn(ongoing.id, target.stuNoSnapshot);
            return "模拟结果（" + target.nameSnapshot + "）：" + result.message;
        }, new AppContainer.TaskCallback<String>() {
            @Override
            public void onSuccess(String value) {
                if (getView() == null) {
                    return;
                }
                btnMockCheckIn.setEnabled(true);
                Toast.makeText(requireContext(), value, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(Throwable error) {
                if (getView() == null) {
                    return;
                }
                btnMockCheckIn.setEnabled(true);
                Toast.makeText(requireContext(), "模拟失败：" + message(error), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * 模拟一条 BLE 签到：真实走帧协议（拆帧 → 按序写入 → 重组 → 统一业务层 → 结果帧），
     * 仅跳过蓝牙硬件。用于没有 BLE 外设真机时验证协议解析、防重与人工优先。
     */
    private void mockBleCheckIn() {
        btnMockBleCheckIn.setEnabled(false);
        container.runTask(() -> {
            AttendanceSession ongoing = service.getOngoingSession();
            if (ongoing == null) {
                return "当前没有进行中的场次，请先在「考勤」页创建场次";
            }
            if (!ongoing.mode.allowsBle()) {
                return "当前场次未启用蓝牙入口，请创建「仅 BLE」或「双入口」场次";
            }
            List<AttendanceRecord> records = service.listRecords(ongoing.id);
            AttendanceRecord target = null;
            for (AttendanceRecord r : records) {
                if (r.status == Status.ABSENT && !r.manualLock
                        && r.source == com.qtzero.attendance.domain.Source.NONE) {
                    target = r;
                    break;
                }
            }
            if (target == null) {
                return "当前场次没有可模拟签到的未到学生";
            }
            TokenManager.RuntimeSnapshot snapshot = service.getRuntimeSnapshot(ongoing.id);
            boolean enabledHere = false;
            String token;
            if (snapshot != null && snapshot.bleEnabled && snapshot.bleToken != null) {
                token = snapshot.bleToken;
            } else {
                token = service.enableBle(ongoing.id);
                enabledHere = true;
            }
            try {
                String code = snapshot != null && snapshot.code != null
                        ? snapshot.code : service.refreshCode(ongoing.id);
                String requestId = UUID.randomUUID().toString();
                int frameCount = MockBleClient.frames(
                        MockBleClient.buildRequestJson(token, target.stuNoSnapshot, code, requestId)).size();
                MockBleClient.MockResult result = MockBleClient.simulate(service, TimeProvider.SYSTEM,
                        Runnable::run, token, target.stuNoSnapshot, code, requestId);
                return "模拟 BLE 结果（" + target.nameSnapshot + "，" + frameCount + " 帧）："
                        + MockBleClient.describe(result.resultCode);
            } catch (GattProtocol.ProtocolException e) {
                return "模拟 BLE 请求被协议拒绝：" + e.getMessage();
            } finally {
                if (enabledHere) {
                    service.disableBle();
                }
            }
        }, new AppContainer.TaskCallback<String>() {
            @Override
            public void onSuccess(String value) {
                if (getView() == null) {
                    return;
                }
                btnMockBleCheckIn.setEnabled(true);
                Toast.makeText(requireContext(), value, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onError(Throwable error) {
                if (getView() == null) {
                    return;
                }
                btnMockBleCheckIn.setEnabled(true);
                Toast.makeText(requireContext(), "模拟 BLE 失败：" + message(error), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static String message(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String m = error.getMessage();
        return m == null || m.trim().isEmpty() ? error.getClass().getSimpleName() : m;
    }
}