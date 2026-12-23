<script lang="ts">
  import { Icon, TextField } from "@figlock/ui";

  type Props = {
    label?: string;
    value: string;
    help?: string;
    error?: string;
    autocomplete?: "off" | "new-password";
    focus?: boolean;
    /** Show the eye button that reveals what was typed. */
    reveal?: boolean;
  };
  let {
    label = "Password",
    value = $bindable(),
    help,
    error,
    autocomplete = "off",
    focus = false,
    reveal = true,
  }: Props = $props();

  let shown = $state(false);
</script>

<TextField
  {label}
  type={shown ? "text" : "password"}
  bind:value
  {help}
  {error}
  {autocomplete}
  {focus}
>
  {#snippet inside()}
    {#if reveal}
      <button
        type="button"
        aria-label={shown ? "Hide password" : "Show password"}
        onclick={() => (shown = !shown)}
        class="inline-flex size-8 items-center justify-center rounded-(--radius-sm) text-text-secondary transition-colors duration-(--duration-fast) hover:bg-surface-sunken hover:text-text"
      >
        <Icon name={shown ? "eye-off" : "eye"} />
      </button>
    {/if}
  {/snippet}
</TextField>
