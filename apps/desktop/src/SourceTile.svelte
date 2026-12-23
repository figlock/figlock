<script lang="ts">
  import { Icon, type IconName } from "@figlock/ui";

  /** One way a vault reaches this Mac, drawn like the tiles on iPhone and iPad (FIG-434). */
  type Props = {
    icon: IconName;
    title: string;
    detail: string;
    large?: boolean;
    testid?: string;
    onclick: () => void;
  };
  let { icon, title, detail, large = false, testid, onclick }: Props = $props();
</script>

<button
  type="button"
  {onclick}
  data-testid={testid}
  class="flex flex-col items-start gap-1 rounded-(--radius-lg) border border-border bg-surface p-4 text-left transition-colors duration-(--duration-fast) hover:border-primary hover:bg-surface-sunken {large
    ? 'min-h-36'
    : 'min-h-32'}"
>
  <span
    class="grid place-items-center rounded-(--radius-sm) bg-primary-subtle text-primary {large
      ? 'size-12'
      : 'size-10'}"
  >
    <Icon name={icon} size={large ? 26 : 22} />
  </span>
  <span class="mt-auto pt-3 font-semibold {large ? 'text-(length:--text-lg)' : ''}">{title}</span>
  <span class="text-(length:--text-sm) text-text-secondary">{detail}</span>
</button>
