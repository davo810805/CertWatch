```java
                    showSection();
                })
                .show();
    }

    private void editService(@Nullable ServiceEntry old) {

        Context context = requireContext();

        LinearLayout form = vertical();
        form.setPadding(dp(8), dp(4), dp(8), 0);

        EditText name = input(
                context,
                "Nombre del servicio",
                InputType.TYPE_CLASS_TEXT
        );

        EditText host = input(
                context,
                "Dirección IP o nombre DNS",
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_URI
        );

        EditText port = input(
                context,
                "Puerto (1-65535)",
                InputType.TYPE_CLASS_NUMBER
        );

        Spinner protocol = new Spinner(context);

        protocol.setAdapter(
                new ArrayAdapter<>(
                        context,
                        android.R.layout.simple_spinner_dropdown_item,
                        new String[]{"TCP", "UDP"}
                )
        );

        if (old != null) {
            name.setText(old.name);
            host.setText(old.host);
            port.setText(String.valueOf(old.port));

            protocol.setSelection(
                    ServiceEntry.UDP.equals(old.protocol) ? 1 : 0
            );
        }

        form.addView(name);
        form.addView(host);
        form.addView(port);
        form.addView(text("Protocolo", 13, true));
        form.addView(protocol);

        new MaterialAlertDialogBuilder(context)
                .setTitle(
                        old == null
                                ? "Agregar servicio"
                                : "Editar servicio"
                )
                .setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Guardar", (dialog, which) -> {

                    String serviceName =
                            name.getText().toString().trim();

                    String serviceHost =
                            host.getText().toString().trim();

                    String portText =
                            port.getText().toString().trim();

                    int portNumber;

                    try {
                        portNumber = Integer.parseInt(portText);
                    } catch (Exception ex) {
                        toast("Puerto inválido");
                        return;
                    }

                    if (serviceName.isEmpty()
                            || serviceHost.isEmpty()
                            || portNumber < 1
                            || portNumber > 65535) {

                        toast(
                                "Completa nombre, dirección y un puerto válido"
                        );
                        return;
                    }

                    String selectedProtocol =
                            protocol.getSelectedItem().toString();

                    ServiceEntry entry;

                    if (old == null) {

                        entry = new ServiceEntry(
                                UUID.randomUUID().toString(),
                                serviceName,
                                serviceHost,
                                portNumber,
                                selectedProtocol
                        );

                        boolean added = ServiceStore.add(
                                context,
                                entry
                        );

                        if (!added) {
                            toast(
                                    "Ese servicio ya existe o los datos no son válidos"
                            );
                            return;
                        }

                        toast("Servicio agregado");

                    } else {

                        entry = new ServiceEntry(
                                old.id,
                                serviceName,
                                serviceHost,
                                portNumber,
                                selectedProtocol
                        );

                        boolean updated = ServiceStore.update(
                                context,
                                entry
                        );

                        if (!updated) {
                            toast(
                                    "No se pudo actualizar. Comprueba que no exista otro servicio igual."
                            );
                            return;
                        }

                        toast("Servicio actualizado");
                    }

                    showSection();
                })
                .show();
    }

    private void chooseInterval() {

        String[] values = {
                "15 segundos",
                "30 segundos",
                "60 segundos",
                "2 minutos",
                "5 minutos",
                "10 minutos",
                "30 minutos",
                "60 minutos"
        };

        int[] seconds = {
                15, 30, 60, 120, 300, 600, 1800, 3600
        };

        int current = ServiceStore.intervalSeconds(
                requireContext()
        );

        int selected = 2;

        for (int i = 0; i < seconds.length; i++) {
            if (seconds[i] == current) {
                selected = i;
                break;
            }
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Intervalo de verificación")
                .setSingleChoiceItems(
                        values,
                        selected,
                        (dialog, which) -> {

                            ServiceStore.setIntervalSeconds(
                                    requireContext(),
                                    seconds[which]
                            );

                            if ("RUNNING".equals(
                                    ServiceStore.state(requireContext())
                            )) {
                                ServiceMonitorService.send(
                                        requireContext(),
                                        ServiceMonitorService.ACTION_INTERVAL_CHANGED
                                );
                            }

                            dialog.dismiss();
                            showSection();
                        }
                )
                .setNegativeButton("Cancelar", null)
                .show();
    }
