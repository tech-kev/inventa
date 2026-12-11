import { CircleCheckIcon, InfoIcon, Loader2Icon, OctagonXIcon, TriangleAlertIcon } from "lucide-react"
import { Toaster as Sonner, type ToasterProps } from "sonner"

/** Dark toasts at the bottom centre, with an optional "Rückgängig" action (prototype). */
const Toaster = (props: ToasterProps) => {
  return (
    <Sonner
      position="bottom-center"
      className="toaster group"
      icons={{
        success: <CircleCheckIcon className="size-4 text-inverse-accent" />,
        info: <InfoIcon className="size-4" />,
        warning: <TriangleAlertIcon className="size-4 text-[#FBBF24]" />,
        error: <OctagonXIcon className="size-4 text-[#F87171] dark:text-danger" />,
        loading: <Loader2Icon className="size-4 animate-spin" />,
      }}
      toastOptions={{
        unstyled: true,
        classNames: {
          toast:
            "flex min-h-12 w-full items-center gap-3 rounded-[14px] bg-inverse py-1 pr-2 pl-4 text-sm text-inverse-foreground shadow-[0_8px_24px_rgba(0,0,0,.25)]",
          title: "font-normal",
          description: "text-xs opacity-75",
          content: "flex-1 py-2",
          actionButton:
            "h-10 shrink-0 cursor-pointer rounded-[10px] px-2.5 text-sm font-bold text-inverse-accent hover:bg-white/10 dark:hover:bg-black/10",
          cancelButton: "h-10 shrink-0 cursor-pointer rounded-[10px] px-2.5 text-sm opacity-75",
          icon: "shrink-0",
        },
      }}
      {...props}
    />
  )
}

export { Toaster }
