#!/bin/sh
# 一時領域だけを使い、端末の設定・プロセスには触れずに異常系を再現する。
set -e
module=$(cd "$(dirname "$0")/../module" && pwd)
for script in "$module"/*.sh; do sh -n "$script"; done
sandbox=$(mktemp -d)
trap 'rm -rf "$sandbox"' 0
trap 'exit 1' HUP INT TERM
MODDIR=$sandbox

fail() {
    echo "失敗: $*" >&2
    exit 1
}

# テスト用コピーに限り、カーネルのファイルと外部コマンドを差し替える。
sed 's|^CONF_DIR=.*|CONF_DIR="$MODDIR/state"|
     s|^PROC_DIR=.*|PROC_DIR="$MODDIR/proc"|
     s|^BLOCK_DIR=.*|BLOCK_DIR="$MODDIR/sys/block"|
     s|^DEV_BLOCK_DIR=.*|DEV_BLOCK_DIR="$MODDIR/dev/block"|
     s|^read_value()|read_file_value()|
     s|^read_stat()|read_proc_stat()|' "$module/common.sh" > "$MODDIR/common.sh"
cat >> "$MODDIR/common.sh" <<'MOCK'

read_value() {
    case "$1" in "$PROC_DIR"/*/cmdline) cmdline_reads=$((cmdline_reads + 1)) ;; esac
    read_file_value "$1"
}
read_stat() {
    if [ "$1" = "$$" ]; then
        stat_start=1234
        stat_state=S
    else
        read_proc_stat "$1"
    fi
}
write_stat() {
    printf '%s (a ) b) S 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 %s 1 0 %s 0\n' \
        "${1##*/}" "$2" "$3" > "$PROC_DIR/$1/stat"
}
ps() { echo '4242 game.one'; }
renice() {
    [ "$1" = -n ] && [ "$3" = -p ] && [ "$4" = 4243 ] || return 1
    [ ! -f "$MODDIR/fail-nice" ] || return 1
    read_stat "4242/task/$4" || return 1
    write_stat "4242/task/$4" "$((stat_nice + $2))" "$stat_start"
}
pm() {
    [ "$*" = 'list packages' ] && [ ! -f "$MODDIR/fail-pm" ] || return 1
    if [ -f "$MODDIR/hold-pm" ]; then
        : > "$MODDIR/pm-ready"
        retries=0
        while [ -f "$MODDIR/hold-pm" ] && [ "$retries" -lt 50 ]; do
            sleep 0.1
            retries=$((retries + 1))
        done
    fi
    printf 'package:system.game\npackage:app.game\npackage:old.game\n'
}
dumpsys() { echo '[Name:system.game mode:1]'; }
am() { return 1; }
stat() { printf '200\n'; }
MOCK
sed 's|path=/dev/|path="$MODDIR"/dev/|g
     s|^CPU_DIR=.*|CPU_DIR="$MODDIR/sys/devices/system/cpu"|
     /system\/bin\/renice/d
     /if write_setting "\$target"; then/a\
            [ -f "$PENDING_FILE" ] || exit 41\
            [ ! -f "$MODDIR/interrupt" ] || exit 42
    ' "$module/apply.sh" > "$MODDIR/apply.sh"
sed '/^MODDIR=/d; /^register_daemon$/,$d' "$module/daemon.sh" > "$MODDIR/monitor-functions.sh"
. "$MODDIR/common.sh"
mkdir -p "$PROC_DIR/sys/kernel/random" "$PROC_DIR/sys/vm" "$CONF_DIR" "$PROC_DIR/4242/task/4243"
printf 'aabb-1234\n' > "$PROC_DIR/sys/kernel/random/boot_id"
run_apply() { sh "$MODDIR/apply.sh" "$@"; }

# 構文と設定の末尾改行、重複、無効値、旧設定の上書きを確認する。
printf ' enabled = 1\r\nenabled = 0 # 停止\nenabled=x\nmem_clean_on_enter=0\ntrim_cached_on_enter=1\nsysbg_uclamp_max=50\nsysbg_uclamp_max=101\ngame_swappiness=009\nthread_boost=0' > "$CONF_FILE"
load_config
[ "$enabled:$trim_cached_on_enter:$drop_slab_on_enter:$sysbg_uclamp_max:$game_swappiness:$thread_boost" = 0:1:0:50:9:0 ] || fail 設定
if run_apply enter game.one; then fail 無効時の自動適用; fi
[ ! -f "$ACTIVE_FILE" ] || fail 無効時の状態
run_apply manual-enter
run_apply exit

# コアの性能順・許可範囲・オンライン状態が異なる場合と情報不足時の動作を確認する。
(
    cpu_dir="$MODDIR/sys/devices/system/cpu"
    restricted="$MODDIR/dev/cpuset/restricted/cpus"
    mkdir -p "${restricted%/*}"
    for index in 0 1 2 3 4 5; do
        mkdir -p "$cpu_dir/cpu$index"
        printf '384\n' > "$cpu_dir/cpu$index/cpu_capacity"
    done
    printf '0-5\n' > "$cpu_dir/online"
    printf '0-5\n' > "$restricted"
    run_apply manual-enter
    [ "$(cat "$restricted")" = 0-1 ] || fail 連続コア
    run_apply exit
    [ "$(cat "$restricted")" = 0-5 ] || fail コア復元
    printf '1024\n' > "$cpu_dir/cpu0/cpu_capacity"
    printf '0,2-5\n' > "$restricted"
    printf '0-2,4-5\n' > "$cpu_dir/online"
    run_apply manual-enter
    [ "$(cat "$restricted")" = 2,4 ] || fail 許可済みの低性能コア
    run_apply exit
    rm "$cpu_dir/cpu2/cpu_capacity"
    run_apply manual-enter
    [ "$(cat "$restricted")" = 0,2-5 ] || fail コア性能不明
    run_apply exit
    rm "$restricted"
)

# 先読みの適用・復元は同じ機器に限定し、外部媒体と旧版の復元先を区別する。
(
    printf 'mem_clean_on_enter=0\nthread_boost=0\n' > "$CONF_FILE"
    queue() { printf '%s/%s/queue/read_ahead_kb' "$BLOCK_DIR" "$1"; }
    make_disk() {
        mkdir -p "$BLOCK_DIR/$1/queue"
        printf '%s\n' "$2" > "$BLOCK_DIR/$1/removable"
        printf '512\n' > "$(queue "$1")"
    }
    make_disk mmcblk1 0
    make_disk mmcblk0boot0 0
    make_disk mmcblk0 1
    make_disk usb1/sda 0
    ln -s "$BLOCK_DIR/usb1/sda" "$BLOCK_DIR/sda"
    run_apply manual-enter
    [ ! -s "$BASE_FILE" ] || fail 外部ストレージ
    run_apply exit
    rm "$BLOCK_DIR/sda"
    make_disk mmcblk0 0
    run_apply manual-enter
    [ "$(cat "$(queue mmcblk0)")" = 128 ] && grep -qx read_ahead_mmcblk0=512 "$BASE_FILE" || fail eMMC適用
    make_disk sda 0
    printf '384\n' > "$(queue sda)"
    mv "$(queue mmcblk0)" "$MODDIR/offline"
    if run_apply exit 2>"$MODDIR/error"; then fail 復元先の消失; fi
    [ "$(cat "$(queue sda)")" = 384 ] || fail 別デバイスへの復元
    mv "$MODDIR/offline" "$(queue mmcblk0)"
    run_apply recover
    [ "$(cat "$(queue mmcblk0)")" = 512 ] || fail eMMC復元

    for disk in ufs0 sdb; do
        make_disk "$disk" 0
        mkdir -p "$DEV_BLOCK_DIR/by-name" "$BLOCK_DIR/$disk/${disk}1"
        : > "$DEV_BLOCK_DIR/${disk}1"
        ln -s "$DEV_BLOCK_DIR/${disk}1" "$DEV_BLOCK_DIR/by-name/userdata"
        run_apply manual-enter
        [ "$(cat "$(queue "$disk")")" = 128 ] && [ "$(cat "$(queue sda)")" = 384 ] || fail userdata優先
        run_apply status | grep -qx read_ahead=128 || fail 先読み状態
        run_apply exit
        [ "$(cat "$(queue "$disk")")" = 512 ] || fail UFS復元
        rm "$DEV_BLOCK_DIR/by-name/userdata"
    done
    ln -s "$DEV_BLOCK_DIR/unknown" "$DEV_BLOCK_DIR/by-name/userdata"
    run_apply manual-enter
    [ ! -s "$BASE_FILE" ] || fail userdata不明
    run_apply exit
    printf 'read_ahead=256\n' > "$BASE_FILE"
    run_apply recover
    [ "$(cat "$(queue sda)")" = 256 ] || fail 旧版の先読み復元
    rm -rf "$MODDIR/sys/block" "$MODDIR/dev/block"
)

# ロック保持者と後続保持者の保護、および開始時刻の異なる古いロックの回収。
(
    mkdir "$LOCK_DIR"
    live="$LOCK_DIR/owner.$$.1234.aabb-1234"
    : > "$live"
    if acquire_lock 0; then fail 生存ロック; fi
    [ -f "$live" ] || fail ロック消失
    mv "$live" "$LOCK_DIR/owner.$$.1233.aabb-1234"
    acquire_lock 0 || fail 古いロック
    mv "$lock_owner" "$LOCK_DIR/owner.99.99.aabb-1234"
    release_lock
    [ -f "$LOCK_DIR/owner.99.99.aabb-1234" ] || fail 後続ロック
    rm "$LOCK_DIR/owner.99.99.aabb-1234"
    rmdir "$LOCK_DIR"
)
# ロック待ちの間に無効化された自動要求が、古い設定を使わないことを確認する。
(
    printf 'enabled=1\nmem_clean_on_enter=0' > "$CONF_FILE"
    acquire_lock 0
    run_apply enter game.one &
    waiting=$!
    sleep 0.2
    printf 'enabled=0\nthread_boost=0' > "$CONF_FILE"
    release_lock
    if wait "$waiting"; then fail ロック待機中の無効化; fi
    [ ! -f "$ACTIVE_FILE" ] || fail 古い自動要求
)
(
    . "$MODDIR/monitor-functions.sh"
    brightness="$MODDIR/brightness"
    BACKLIGHT_PATHS="$brightness$LF"
    if is_screen_off; then fail 読取失敗; fi
    for invalid in '' '不明' '0x0' '1'; do
        printf '%s' "$invalid" > "$brightness"
        if is_screen_off; then fail 誤消灯; fi
    done
    printf 0 > "$brightness"
    is_screen_off || fail 消灯
    BACKLIGHT_PATHS="$brightness$LF$MODDIR/missing$LF"
    if is_screen_off; then fail 一部読取失敗; fi
    printf 'game.one\ngame.two' > "$AUTO_LIST"
    printf 'game.two' > "$EXCLUDE_LIST"
    cache_presence=""
    reload_cache_if_needed
    [ "$cached_enabled:$cached_thread_boost" = 0:0 ] && [ "$cached_targets" = "${LF}game.one$LF" ] || fail キャッシュ

    # 未検出・検出の両方で、同じ PID 列ならコマンド行を開き直さない。
    TOP_APP_PROCS="$MODDIR/cgroup.procs"
    mkdir -p "$PROC_DIR/4244"
    printf '4244\n4242' > "$TOP_APP_PROCS"
    printf 'app.home' > "$PROC_DIR/4244/cmdline"
    printf 'game.new:renderer' > "$PROC_DIR/4242/cmdline"
    cmdline_reads=0
    if detect_top_game; then fail 対象外のゲーム; fi
    reload_cache_if_needed
    if detect_top_game; then fail 未検出の再利用; fi
    [ "$cmdline_reads" = 2 ] || fail 未検出時の再読込

    # すでに前面にいるゲームを対象に加えた場合は、同じ PID 列でも再検出する。
    printf 'game.new\n' > "$INCLUDE_LIST"
    reload_cache_if_needed
    detect_top_game && [ "$DETECTED_GAME" = game.new ] || fail 対象追加後の再検出
    DETECTED_GAME=""
    detect_top_game && [ "$DETECTED_GAME" = game.new ] || fail 検出結果の再利用
    [ "$cmdline_reads" = 4 ] || fail 検出時の再読込
    printf '4244\n' > "$TOP_APP_PROCS"
    if detect_top_game; then fail 末尾のゲーム終了; fi
    [ -z "$DETECTED_GAME" ] && [ "$cmdline_reads" = 5 ] || fail PID列変更後の再評価
)

# 時刻を固定し、同期済み・更新あり・取得失敗・パッケージ情報なしを区別する。
(
    PACKAGES_XML="$MODDIR/packages.xml"
    . "$MODDIR/monitor-functions.sh"
    calls=0
    apply_command() {
        [ "$*" = sync-games ] || fail 同期以外の呼び出し
        calls=$((calls + 1))
        run_apply "$@"
    }
    touch -t 200001010000 "$PACKAGES_XML"
    sync_games_if_needed
    [ "$calls" = 1 ] && [ -f "$PACKAGES_STAMP" ] || fail 初回同期
    touch -t 200001010000 "$PACKAGES_STAMP"
    sync_games_if_needed
    [ "$calls" = 1 ] || fail 未更新時の同期
    touch -t 200001020000 "$PACKAGES_XML"
    : > "$MODDIR/fail-pm"
    if sync_games_if_needed; then fail 同期失敗の見落とし; fi
    [ "$PACKAGES_XML" -nt "$PACKAGES_STAMP" ] || fail 失敗時の同期時刻更新
    rm "$MODDIR/fail-pm"
    sync_games_if_needed
    [ "$calls" = 3 ] || fail 更新後の再同期
    sync_games_if_needed
    [ "$calls" = 3 ] || fail 同期成功後の重複実行
    rm "$PACKAGES_XML"
    sync_games_if_needed
    sync_games_if_needed
    [ "$calls" = 5 ] || fail パッケージ情報がない場合の定期同期
)

# 一覧保存中に同期結果が消えず、システムゲームも残る。取得失敗時には置換しない。
printf 'old.game' > "$AUTO_LIST"
printf 'auto app.game\ninclude manual.game\nexclude system.game' | run_apply save-games
[ "$(cat "$AUTO_LIST")" = "$(printf 'app.game\nold.game\nsystem.game')" ] || fail 自動同期
[ "$(cat "$INCLUDE_LIST")" = manual.game ] && [ "$(cat "$EXCLUDE_LIST")" = system.game ] || fail 手動一覧
: > "$MODDIR/fail-pm"
if printf 'include lost.game' | run_apply save-games; then fail 一覧取得失敗; fi
[ "$(cat "$INCLUDE_LIST")" = manual.game ] || fail 置換前の中断
rm "$MODDIR/fail-pm"

# 一覧の保存中にもう一つの同期要求を送り、両方の新規ゲームが残ることを確認する。
rm "$AUTO_LIST"
: > "$MODDIR/hold-pm"
printf 'auto app.game\ninclude manual.game\n' | run_apply save-games &
writer=$!
attempts=0
while [ ! -f "$MODDIR/pm-ready" ] && [ "$attempts" -lt 30 ]; do
    sleep 0.1
    attempts=$((attempts + 1))
done
[ -f "$MODDIR/pm-ready" ] || fail 一覧保存の準備
printf 'auto old.game\n' | run_apply merge-games &
merger=$!
sleep 0.1
rm "$MODDIR/hold-pm"
wait "$writer"
wait "$merger"
[ "$(cat "$AUTO_LIST")" = "$(printf 'app.game\nold.game\nsystem.game')" ] || fail 同時同期
[ "$(cat "$INCLUDE_LIST")" = manual.game ] || fail 同時保存

# 読めない設定は変更せず、書き戻せない項目だけを再試行する。
printf 'mem_clean_on_enter=0\nthread_boost=1' > "$CONF_FILE"
swap="$PROC_DIR/sys/vm/swappiness"
interval="$PROC_DIR/sys/vm/stat_interval"
printf 73 > "$swap"
: > "$interval"
run_apply manual-enter
[ "$(cat "$swap")" = 15 ] && [ ! -s "$interval" ] || fail 適用
[ "$(cat "$BASE_FILE")" = swappiness=73 ] || fail 固定値補完
run_apply exit
printf 12 > "$interval"
run_apply manual-enter
[ "$(cat "$interval")" = 60 ] || fail 複数項目の適用
rm "$swap"
if run_apply exit 2>"$MODDIR/error"; then fail 復元失敗の見落とし; fi
[ -f "$ACTIVE_FILE" ] && [ -f "$PENDING_FILE" ] && [ "$(cat "$BASE_FILE")" = swappiness=73 ] || fail 失敗記録
[ "$(cat "$interval")" = 12 ] || fail 成功項目の復元
printf 24 > "$interval"
printf 15 > "$swap"
run_apply recover
[ "$(cat "$interval")" = 24 ] || fail 成功項目の再書込
[ "$(cat "$swap")" = 73 ] && [ ! -f "$ACTIVE_FILE" ] && [ ! -f "$BASE_FILE" ] || fail 復元再試行
: > "$MODDIR/interrupt"
result=0
run_apply manual-enter || result=$?
[ "$result" = 42 ] && [ ! -f "$ACTIVE_FILE" ] && [ -f "$PENDING_FILE" ] || fail 適用途中
rm "$MODDIR/interrupt"
run_apply recover
[ "$(cat "$swap")" = 73 ] && [ ! -f "$PENDING_FILE" ] || fail 中断復元

# 描画スレッドの初期値を再走査でも保持し、切替・無効化・再利用を区別する。
write_stat 4242 0 100
write_stat 4242/task/4243 5 101
printf 'Vulkan Submissi' > "$PROC_DIR/4242/task/4243/comm"
check_nice() {
    read_stat 4242/task/4243 && [ "$stat_nice" = "$1" ] || fail "nice=$1"
}
: > "$MODDIR/fail-nice"
run_apply enter game.one
check_nice 5
[ ! -f "$CONF_DIR/nice.4242.4243.100.101" ] || fail 優先度変更失敗の記録
rm "$MODDIR/fail-nice"
run_apply boost-threads game.one
check_nice -4
write_stat 4242/task/4243 1 101
run_apply boost-threads game.one
check_nice -4
run_apply enter game.two
check_nice 5
run_apply enter game.one
printf 'mem_clean_on_enter=0\nthread_boost=0' | run_apply save-config
check_nice 5
printf 'mem_clean_on_enter=0\nthread_boost=1' | run_apply save-config
check_nice -4
: > "$MODDIR/fail-nice"
if run_apply exit 2>"$MODDIR/error"; then fail 優先度復元失敗; fi
[ -f "$CONF_DIR/nice.4242.4243.100.101" ] && [ -f "$BASE_FILE" ] || fail 優先度再試行
rm "$MODDIR/fail-nice"
run_apply recover
check_nice 5
run_apply enter game.one
write_stat 4242/task/4243 8 102
run_apply exit
check_nice 8
run_apply enter game.one
write_stat 4242 0 103
run_apply exit
check_nice -4
write_stat 4242/task/4243 6 103
run_apply enter game.one
check_nice -4
cp "$module/uninstall.sh" "$MODDIR/uninstall.sh"
sh "$MODDIR/uninstall.sh"
check_nice 6

# 同一ブートでの更新と別ブートでの初期化。
run_apply manual-enter
run_apply recover
grep -qx swappiness=73 "$BASE_FILE" || fail 同一ブート
printf 'ccdd-1234\n' > "$PROC_DIR/sys/kernel/random/boot_id"
printf 86 > "$swap"
run_apply recover
[ "$(cat "$swap")" = 86 ] && [ ! -f "$ACTIVE_FILE" ] && [ ! -f "$BASE_FILE" ] || fail 再起動
run_apply manual-enter
run_apply uninstall
[ "$(cat "$swap")" = 86 ] || fail 新ベースライン

# 旧版に起動識別子がない場合も、同一ブート中の記録だけを引き継ぐ。
run_apply manual-enter
rm "$BOOT_FILE"
printf 'btime 100' > "$PROC_DIR/stat"
run_apply recover
[ -f "$ACTIVE_FILE" ] && [ -f "$BASE_FILE" ] || fail 旧版の同一ブート移行
rm "$BOOT_FILE"
printf 'btime 300' > "$PROC_DIR/stat"
printf 94 > "$swap"
run_apply recover
[ ! -f "$ACTIVE_FILE" ] && [ ! -f "$BASE_FILE" ] && [ "$(cat "$swap")" = 94 ] || fail 旧版の前回起動

# 同じ PID のまま画面を復帰させ、続けて適用状態を変えて終了確認まで進める。
(
    . "$MODDIR/monitor-functions.sh"
    GGD_DAEMON="4242 103"
    printf '%s\n' "$GGD_DAEMON" > "$PID_FILE"
    TOP_APP_PROCS="$MODDIR/cgroup.procs"
    printf '4242\n' > "$TOP_APP_PROCS"
    printf 'app.home' > "$PROC_DIR/4242/cmdline"
    cached_targets="${LF}game.one$LF"
    cached_enabled=1
    cached_thread_boost=1
    cmdline_reads=0
    ticks=0
    waits=""
    sync_checks=""
    reload_cache_if_needed() { :; }
    is_screen_off() { [ "$ticks" = 1 ]; }
    sync_games_if_needed() { sync_checks="$sync_checks $ticks"; }
    apply_command() {
        [ "$*" = 'exit left-game' ] && [ "$ticks" = 4 ] || fail 終了確認のタイミング
        rm "$ACTIVE_FILE"
    }
    sleep() {
        ticks=$((ticks + 1))
        waits="$waits $1"
        case "$ticks" in
            1) sync_tick=718 ;;
            3)
                [ "$cmdline_reads" = 2 ] || fail 画面復帰時の再評価
                printf game.one > "$ACTIVE_FILE"
                ;;
            4) [ "$cmdline_reads" = 3 ] || fail 適用状態変更時の再評価 ;;
            5) rm "$PID_FILE" ;;
        esac
    }
    monitor
    [ "$waits" = ' 5 30 5 2 2' ] && [ ! -f "$ACTIVE_FILE" ] || fail 待機間隔と終了確認
    [ "$sync_checks" = ' 3' ] || fail 点灯中の720回ごとの同期判定
)

# 監視ループを仮想時間で進め、無効時に定期起動しないことを確認する。
for enabled_flag in 0 1; do
    (
        . "$MODDIR/monitor-functions.sh"
        GGD_DAEMON="4242 103"
        printf '%s\n' "$GGD_DAEMON" > "$PID_FILE"
        printf game.one > "$ACTIVE_FILE"
        ticks=0
        calls=0
        reload_cache_if_needed() { cached_enabled=1; cached_thread_boost=$enabled_flag; }
        is_screen_off() { return 1; }
        detect_top_game() { DETECTED_GAME=game.one; }
        apply_command() {
            [ "$1" = boost-threads ] || fail 予期しない適用
            calls=$((calls + 1))
        }
        sleep() {
            [ "$1" = 2 ] || fail ゲーム中の待機間隔
            ticks=$((ticks + 1))
            if [ "$ticks" -ge 16 ]; then rm -f "$PID_FILE"; fi
        }
        monitor
        [ "$calls" = "$((enabled_flag * 2))" ] || fail 定期ブースト
        rm "$ACTIVE_FILE"
    )
done

# 実プロセスを停止せず、PID・開始時刻・スクリプト名の照合と強制終了前の再確認を検証する。
printf '4242 103\n' > "$PID_FILE"
printf 'sh\000%s/daemon.sh\000' "$MODDIR" > "$PROC_DIR/4242/cmdline"
daemon_running || fail デーモン識別
# 登録済みの監視を残し、同一番号でも開始時刻が異なれば新規登録できる。
sed '/^monitor$/c\
printf "%s\\n" "$GGD_DAEMON" > "$MODDIR/registered"
' "$module/daemon.sh" > "$MODDIR/daemon.sh"
sh "$MODDIR/daemon.sh"
[ ! -f "$MODDIR/registered" ] && [ "$(cat "$PID_FILE")" = "4242 103" ] || fail 多重起動
printf '4242 99\n' > "$PID_FILE"
sh "$MODDIR/daemon.sh"
[ -s "$MODDIR/registered" ] && [ ! -f "$PID_FILE" ] || fail 再利用後の起動
printf '4242\n' > "$PID_FILE"
if daemon_running; then fail 開始時刻欠落; fi
daemon_running upgrade || fail 旧版停止時の照合
printf '4242 103\n' > "$PID_FILE"
write_stat 4242 0 104
if daemon_running; then fail 開始時刻の不一致; fi
write_stat 4242 0 103
printf 'sh\000other\000' > "$PROC_DIR/4242/cmdline"
if daemon_running; then fail コマンド行の不一致; fi
printf 'sh\000%s/daemon.sh\000' "$MODDIR" > "$PROC_DIR/4242/cmdline"
(
    sleep() { :; }
    kill() {
        printf '%s\n' "$*" >> "$MODDIR/signals"
        if [ "$1" = -9 ]; then write_stat 4242 0 104; fi
    }
    stop_daemon
    [ "$(cat "$MODDIR/signals")" = "$(printf '4242\n-9 4242')" ] || fail 停止順
)
echo 'モジュールの回帰テストに成功しました'
