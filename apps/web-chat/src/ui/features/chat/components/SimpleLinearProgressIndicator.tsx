export function SimpleLinearProgressIndicator({
  progress
}: {
  progress?: number | null;
}) {
  if (progress === null || progress === undefined || !Number.isFinite(progress)) {
    return (
      <div
        aria-label="正在处理"
        className="simple-linear-progress is-indeterminate"
        role="progressbar"
      >
        <div className="simple-linear-progress-bar is-indeterminate" />
      </div>
    );
  }

  const normalizedProgress = Math.max(0, Math.min(1, progress));
  return (
    <div
      aria-valuemax={100}
      aria-valuemin={0}
      aria-valuenow={Math.round(normalizedProgress * 100)}
      className="simple-linear-progress"
      role="progressbar"
    >
      <div className="simple-linear-progress-bar" style={{ width: `${normalizedProgress * 100}%` }} />
    </div>
  );
}
