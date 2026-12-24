#!/system/bin/sh
# Galaxy Game Diet: ゲーム突入時の安全ブースト適用・終了時の完全復元スクリプト
MODDIR=${0%/*}
CONF_DIR="/data/adb/galaxy_game_diet"
CONF_FILE="$CONF_DIR/config.conf"
BASE_FILE="$CONF_DIR/saved_baseline.conf"
ACTIVE_FILE="$CONF_DIR/active_game"
AUTO_LIST="$CONF_DIR/auto_games.list"
LOG_FILE="$MODDIR/last_event.log"
LOCK_DIR="$MODDIR/.apply.lock"

CMD="${1:-status}"
ARG2="${2:-manual}"

mkdir -p "$CONF_DIR"

# 既定値（実機検証で効果を確認済みの推奨プロファイル）
enabled="1"
cpu_focus="1"
sysbg_uclamp_max="35"
vm_io_tune="1"
game_swappiness="15"
trim_cached_on_enter="1"
drop_slab_on_enter="1"
thread_boost="1"

load_config() {
    [ -f "$CONF_FILE" ] || return 0
    while IFS='=' read -r raw_k raw_v; do
        k=$(echo "$raw_k" | tr -d ' \t\r')
        v=$(echo "$raw_v" | sed 's/#.*//' | tr -d ' \t\r')
        [ -z "$k" ] && continue
        case "$k" in
            enabled)
                [ "$v" = "0" ] || [ "$v" = "1" ] && enabled="$v"
                ;;
            cpu_focus)
                [ "$v" = "0" ] || [ "$v" = "1" ] && cpu_focus="$v"
                ;;
            sysbg_uclamp_max)
                case "$v" in
                    max) sysbg_uclamp_max="max" ;;
                    ''|*[!0-9]*) ;;
                    *) [ "$v" -ge 15 ] && [ "$v" -le 100 ] && sysbg_uclamp_max="$v" ;;
                esac
                ;;
            vm_io_tune)
                [ "$v" = "0" ] || [ "$v" = "1" ] && vm_io_tune="$v"
                ;;
            game_swappiness)
                case "$v" in
                    ''|*[!0-9]*) ;;
                    *) [ "$v" -ge 1 ] && [ "$v" -le 60 ] && game_swappiness="$v" ;;
                esac
                ;;
            mem_clean_on_enter)
                # 旧設定キーとの後方互換
                if [ "$v" = "0" ] || [ "$v" = "1" ]; then
                    trim_cached_on_enter="$v"
                    drop_slab_on_enter="$v"
                fi
                ;;
            trim_cached_on_enter)
                [ "$v" = "0" ] || [ "$v" = "1" ] && trim_cached_on_enter="$v"
                ;;
            drop_slab_on_enter)
                [ "$v" = "0" ] || [ "$v" = "1" ] && drop_slab_on_enter="$v"
                ;;
            thread_boost)
                [ "$v" = "0" ] || [ "$v" = "1" ] && thread_boost="$v"
                ;;
        esac
    done < "$CONF_FILE"
}

acquire_lock() {
    i=0
    while ! mkdir "$LOCK_DIR" 2>/dev/null; do
        i=$((i + 1))
        if [ "$i" -ge 15 ]; then
            rm -rf "$LOCK_DIR"
            mkdir "$LOCK_DIR" 2>/dev/null || return 1
            break
        fi
        sleep 1
    done
    trap 'rm -rf "$LOCK_DIR"' EXIT
    # 解放直後に別プロセスが取得したロックを EXIT で再度削除しない。
    trap 'trap - EXIT; rm -rf "$LOCK_DIR"; exit 143' INT TERM
}

log_line() {
    echo "[$(date '+%H:%M:%S')] $*" >> "$LOG_FILE"
    # ログ肥大化を防ぐため最新 80 行のみ保持する
    if [ "$(wc -l < "$LOG_FILE" 2>/dev/null || echo 0)" -gt 100 ]; then
        tail -n 80 "$LOG_FILE" > "${LOG_FILE}.tmp" 2>/dev/null && mv "${LOG_FILE}.tmp" "$LOG_FILE"
    fi
    chmod 0644 "$LOG_FILE" 2>/dev/null || true
}

save_baseline_if_needed() {
    [ -f "$BASE_FILE" ] && return 0
    b_top_lat=$(cat /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null | tr -d ' \t\r\n')
    b_sysbg=$(cat /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null | tr -d ' \t\r\n')
    b_rest=$(cat /dev/cpuset/restricted/cpus 2>/dev/null | tr -d ' \t\r\n')
    b_swap=$(sysctl -n vm.swappiness 2>/dev/null | tr -d ' \t\r\n')
    b_stat=$(sysctl -n vm.stat_interval 2>/dev/null | tr -d ' \t\r\n')
    b_ra=$(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null | tr -d ' \t\r\n')
    {
        echo "top_lat=${b_top_lat:-0}"
        echo "sysbg_max=${b_sysbg:-max}"
        echo "rest_cpus=${b_rest:-0-7}"
        echo "swappiness=${b_swap:-60}"
        echo "stat_interval=${b_stat:-10}"
        echo "read_ahead=${b_ra:-512}"
    } > "$BASE_FILE"
    chmod 0644 "$BASE_FILE" 2>/dev/null || true
}

boost_game_threads() {
    pkg="$1"
    [ "$thread_boost" = "1" ] || return 0
    [ -n "$pkg" ] && [ "$pkg" != "manual" ] || return 0
    target_ni=-4
    renice_bin="renice"
    [ -x /system/bin/renice ] && renice_bin="/system/bin/renice"
    # AppGuard 等が同名プロセスを複数フォークする場合があるため全 PID を走査する
    pids=$(ps -Ao PID,NAME 2>/dev/null | awk -v p="$pkg" '$2==p{print $1}')
    [ -n "$pids" ] || return 0
    boosted=0
    for main_pid in $pids; do
        [ -d "/proc/$main_pid/task" ] || continue
        for tdir in "/proc/$main_pid/task"/*; do
            [ -r "$tdir/comm" ] && [ -r "$tdir/stat" ] || continue
            tname=$(cat "$tdir/comm" 2>/dev/null)
            case "$tname" in
                UnityMain|UnityGfxDeviceW|UnityChoreograp|"Vulkan Submissi"|RenderThread|RHIThread|GameThread|kfg-pacer)
                    tid=${tdir##*/}
                    # comm 内の空白（例: "Vulkan Submissi"）で列ズレしないよう最後の ")" 以降から nice（17列目）を取得
                    cur_ni=$(sed 's/.*) //' "$tdir/stat" 2>/dev/null | awk '{print $17}')
                    case "$cur_ni" in
                        ''|*[!0-9-]*) continue ;;
                    esac
                    # 既に target_ni 以上の優先度（数値が小さい）なら触らず冪等性を保つ
                    if [ "$cur_ni" -gt "$target_ni" ]; then
                        # Toybox renice の -n は現在値からの相対増分（POSIX 仕様）
                        delta=$((target_ni - cur_ni))
                        "$renice_bin" -n "$delta" -p "$tid" >/dev/null 2>&1 && boosted=$((boosted + 1))
                    fi
                    ;;
            esac
        done
    done
    echo "$boosted"
}

apply_enter() {
    pkg="$1"
    was_active=0
    [ -f "$ACTIVE_FILE" ] && was_active=1

    save_baseline_if_needed

    # 1. CPU 熱枠＆低遅延集中
    if [ "$cpu_focus" = "1" ]; then
        [ -w /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive ] && echo 1 > /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null || true
        [ -w /dev/cpuctl/system-background/cpu.uclamp.max ] && echo "$sysbg_uclamp_max" > /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null || true
        [ -w /dev/cpuset/restricted/cpus ] && echo "0-1" > /dev/cpuset/restricted/cpus 2>/dev/null || true
    fi

    # 2. スタッター防止 VM / I/O
    if [ "$vm_io_tune" = "1" ]; then
        sysctl -w "vm.swappiness=$game_swappiness" >/dev/null 2>&1 || true
        sysctl -w vm.stat_interval=60 >/dev/null 2>&1 || true
        [ -w /sys/block/sda/queue/read_ahead_kb ] && echo 128 > /sys/block/sda/queue/read_ahead_kb 2>/dev/null || true
    fi

    # 3. ゲーム突入時の安全メモリ確保（キャッシュ済み裏アプリ整理 / 不要 Slab 回収を個別制御）
    cleaned_note="skip"
    if [ "$was_active" = "0" ] && { [ "$trim_cached_on_enter" = "1" ] || [ "$drop_slab_on_enter" = "1" ]; }; then
        avail_before=$(awk '/^MemAvailable:/{print int($2/1024)}' /proc/meminfo 2>/dev/null)
        [ "$trim_cached_on_enter" = "1" ] && { am kill-all >/dev/null 2>&1 || true; }
        [ "$drop_slab_on_enter" = "1" ] && { echo 2 > /proc/sys/vm/drop_caches 2>/dev/null || true; }
        avail_after=$(awk '/^MemAvailable:/{print int($2/1024)}' /proc/meminfo 2>/dev/null)
        cleaned_note="trim=$trim_cached_on_enter,slab=$drop_slab_on_enter(avail ${avail_before:-0}->${avail_after:-0}MB)"
    fi

    # 4. 描画・メインスレッド優先度引き上げ（ゲーム本体無改変・カーネル優先度のみ）
    tboost_cnt=0
    if [ "$thread_boost" = "1" ]; then
        tboost_cnt=$(boost_game_threads "$pkg")
    fi

    echo "$pkg" > "$ACTIVE_FILE"
    chmod 0644 "$ACTIVE_FILE" 2>/dev/null || true
    log_line "ENTER ($pkg): cpu=$cpu_focus(sysbg=$sysbg_uclamp_max) vm=$vm_io_tune(swap=$game_swappiness) mem=$cleaned_note tboost=${tboost_cnt:-0}"
}

apply_exit() {
    reason="$1"
    prev_pkg=$(cat "$ACTIVE_FILE" 2>/dev/null)
    if [ -f "$BASE_FILE" ]; then
        b_top_lat="0"
        b_sysbg="max"
        b_rest="0-7"
        b_swap="60"
        b_stat="10"
        b_ra="512"
        while IFS='=' read -r k v; do
            case "$k" in
                top_lat) [ -n "$v" ] && b_top_lat="$v" ;;
                sysbg_max) [ -n "$v" ] && b_sysbg="$v" ;;
                rest_cpus) [ -n "$v" ] && b_rest="$v" ;;
                swappiness) [ -n "$v" ] && b_swap="$v" ;;
                stat_interval) [ -n "$v" ] && b_stat="$v" ;;
                read_ahead) [ -n "$v" ] && b_ra="$v" ;;
            esac
        done < "$BASE_FILE"

        [ -w /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive ] && echo "$b_top_lat" > /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null || true
        [ -w /dev/cpuctl/system-background/cpu.uclamp.max ] && echo "$b_sysbg" > /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null || true
        [ -w /dev/cpuset/restricted/cpus ] && echo "$b_rest" > /dev/cpuset/restricted/cpus 2>/dev/null || true
        sysctl -w "vm.swappiness=$b_swap" >/dev/null 2>&1 || true
        sysctl -w "vm.stat_interval=$b_stat" >/dev/null 2>&1 || true
        [ -w /sys/block/sda/queue/read_ahead_kb ] && echo "$b_ra" > /sys/block/sda/queue/read_ahead_kb 2>/dev/null || true
        rm -f "$BASE_FILE"
    fi
    rm -f "$ACTIVE_FILE"
    if [ -n "$prev_pkg" ] || [ "$reason" != "idle" ]; then
        log_line "EXIT (${prev_pkg:-none}, reason=$reason): restored baseline"
    fi
}

sync_auto_games() {
    tmp="${AUTO_LIST}.tmp"
    : > "$tmp"
    # Android GameManagerService 登録パッケージを抽出する
    dumpsys game 2>/dev/null | sed -n 's/.*\[Name:\([a-zA-Z0-9._-]*\) .*/\1/p' >> "$tmp" 2>/dev/null || true
    # 管理アプリが書き出した既存の自動検出結果も保持しつつ重複除去する
    if [ -f "$AUTO_LIST" ]; then
        cat "$AUTO_LIST" >> "$tmp" 2>/dev/null || true
    fi
    # インストール済みパッケージのみ残す
    pm list packages -3 2>/dev/null | sed 's/^package://' > "${tmp}.inst"
    if [ -s "${tmp}.inst" ]; then
        awk 'NR==FNR{inst[$1]=1; next} ($1 in inst){print $1}' "${tmp}.inst" "$tmp" | sort -u > "$AUTO_LIST"
    else
        sort -u "$tmp" > "$AUTO_LIST"
    fi
    rm -f "$tmp" "${tmp}.inst"
    chmod 0644 "$AUTO_LIST" 2>/dev/null || true
    cnt=$(wc -l < "$AUTO_LIST" 2>/dev/null | tr -d ' ')
    log_line "SYNC_GAMES: ${cnt:-0} detected games"
}

load_config

case "$CMD" in
    enter)
        acquire_lock || exit 1
        apply_enter "$ARG2"
        ;;
    exit)
        acquire_lock || exit 1
        apply_exit "$ARG2"
        ;;
    sync-games)
        acquire_lock || exit 1
        sync_auto_games
        ;;
    boost-threads)
        boost_game_threads "$ARG2" >/dev/null 2>&1 || true
        ;;
    reload)
        acquire_lock || exit 1
        if [ "$enabled" = "0" ]; then
            apply_exit "disabled"
        elif [ -f "$ACTIVE_FILE" ]; then
            cur_pkg=$(cat "$ACTIVE_FILE" 2>/dev/null)
            # 設定変更を反映するため一度ベースラインへ戻してから再適用（メモリ掃除は再実行しない）
            if [ -f "$BASE_FILE" ]; then
                apply_exit "reload"
            fi
            trim_cached_on_enter="0"
            drop_slab_on_enter="0"
            apply_enter "${cur_pkg:-manual}"
        else
            log_line "RELOAD: standby (enabled=$enabled cpu=$cpu_focus sysbg=$sysbg_uclamp_max vm=$vm_io_tune swap=$game_swappiness trim=$trim_cached_on_enter slab=$drop_slab_on_enter tboost=$thread_boost)"
        fi
        ;;
    status)
        active=$(cat "$ACTIVE_FILE" 2>/dev/null)
        echo "ACTIVE_GAME=${active:-none}"
        echo "CONFIG: enabled=$enabled cpu=$cpu_focus sysbg=$sysbg_uclamp_max vm=$vm_io_tune swap=$game_swappiness trim=$trim_cached_on_enter slab=$drop_slab_on_enter tboost=$thread_boost"
        echo "LIVE: top_lat=$(cat /dev/cpuctl/top-app/cpu.uclamp.latency_sensitive 2>/dev/null) sysbg=$(cat /dev/cpuctl/system-background/cpu.uclamp.max 2>/dev/null) rest=$(cat /dev/cpuset/restricted/cpus 2>/dev/null) swap=$(sysctl -n vm.swappiness 2>/dev/null) stat=$(sysctl -n vm.stat_interval 2>/dev/null) ra=$(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null)"
        ;;
    *)
        echo "usage: apply.sh {enter <pkg>|exit [reason]|sync-games|reload|status}" >&2
        exit 2
        ;;
esac
